package com.projectforecast.web;

import java.time.Clock;
import java.time.OffsetDateTime;
import java.time.temporal.ChronoUnit;
import java.util.List;

import com.projectforecast.PilotPolicy;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
@Profile("local-web")
class PilotIncidents {
    private static final String REQUESTS = """
            select r.id, r.incident_id, r.requester, r.reason, r.requested_at, r.expires_at,
                d.reviewer, d.approved, d.reason as decision_reason, d.decided_at, d.checked_at
            from pilot_resume_request r left join pilot_resume_decision d on d.request_id = r.id
            """;
    private final JdbcClient db;
    private final PilotPolicy policy;
    private final PilotReconciliation reconciliation;
    private final Clock clock;

    PilotIncidents(JdbcClient db, PilotPolicy policy, PilotReconciliation reconciliation, Clock clock) {
        this.db = db;
        this.policy = policy;
        this.reconciliation = reconciliation;
        this.clock = clock;
    }

    @Transactional
    public void pause(String operator, String reason) {
        requireRole(operator, "PILOT_OPERATOR");
        String explanation = text(reason);
        var window = policy.lockForOperator();
        var now = active(window);
        db.sql("update pilot_rehearsal set paused = true where singleton").update();
        db.sql("insert into pilot_pause_incident(operator, reason, paused_at) values (:actor, :reason, :now)")
                .param("actor", operator).param("reason", explanation).param("now", now).update();
        audit(operator, "PAUSE", now);
    }

    @Transactional
    public void request(String operator, long incidentId, String reason) {
        requireRole(operator, "PILOT_OPERATOR");
        String explanation = text(reason);
        var window = policy.lockForOperator();
        var now = active(window);
        requireCurrent(window, incidentId);
        require(!db.sql("""
                select exists(select 1 from pilot_resume_request r where r.incident_id = :incident
                    and r.expires_at > :now and not exists (select 1 from pilot_resume_decision d where d.request_id = r.id))
                """).param("incident", incidentId).param("now", now).query(Boolean.class).single(),
                HttpStatus.CONFLICT, "A resumption request is already pending");
        var expires = now.plusHours(24).isBefore(window.endsAt()) ? now.plusHours(24) : window.endsAt();
        db.sql("""
                insert into pilot_resume_request(incident_id, requester, reason, requested_at, expires_at)
                values (:incident, :actor, :reason, :now, :expires)
                """).param("incident", incidentId).param("actor", operator).param("reason", explanation)
                .param("now", now).param("expires", expires).update();
    }

    @Transactional(isolation = Isolation.REPEATABLE_READ)
    public void decide(String reviewer, long requestId, Boolean approved, String reason) {
        requireRole(reviewer, "PILOT_RESUME_REVIEWER");
        require(approved != null, HttpStatus.BAD_REQUEST, "Choose approval or rejection");
        String explanation = text(reason);
        var window = policy.lockForOperator();
        var now = active(window);
        var request = db.sql(REQUESTS + " where r.id = :id").param("id", requestId).query(Request.class).optional()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Resumption request not found"));
        var incident = requireCurrent(window, request.incidentId());
        require(!request.requester().equals(reviewer) && !incident.operator().equals(reviewer), HttpStatus.FORBIDDEN,
                "An independent reviewer is required");
        require(request.approved() == null && now.isBefore(request.expiresAt()), HttpStatus.CONFLICT,
                "Resumption request is decided or expired");
        OffsetDateTime checkedAt = null;
        if (approved) {
            // Joins this repeatable-read transaction. New exposure cannot race past the policy lock.
            var snapshot = reconciliation.snapshot();
            require("AVAILABLE".equals(snapshot.state()) && snapshot.checkedAt() != null && !snapshot.checks().isEmpty()
                    && snapshot.checks().stream().allMatch(c -> c.discrepancies() == 0 && c.expected() == c.actual()),
                    HttpStatus.CONFLICT, "Credit integrity must reconcile before resumption");
            checkedAt = snapshot.checkedAt();
            now = active(window);
            require(now.isBefore(request.expiresAt()), HttpStatus.CONFLICT, "Resumption request expired");
        }
        int written = db.sql("""
                insert into pilot_resume_decision(request_id, requester, reviewer, approved, reason, decided_at, checked_at)
                values (:id, :requester, :reviewer, :approved, :reason, :now, :checked)
                on conflict (request_id) do nothing
                """).param("id", requestId).param("requester", request.requester()).param("reviewer", reviewer)
                .param("approved", approved).param("reason", explanation).param("now", now).param("checked", checkedAt).update();
        require(written == 1, HttpStatus.CONFLICT, "Resumption request is already decided");
        if (approved) {
            db.sql("update pilot_rehearsal set paused = false where singleton").update();
            audit(reviewer, "RESUME", now);
        }
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public Board board() {
        var window = policy.status();
        var now = now();
        var current = policy.configured() ? latest() : null;
        List<Request> requests = current == null ? List.of() : db.sql(REQUESTS + " where r.incident_id = :id order by r.id desc")
                .param("id", current.id()).query(Request.class).list();
        return new Board(policy.configured(), window.active(now.toInstant()), window.paused(), now, current, requests);
    }

    private Incident latest() {
        return db.sql("select id, operator, reason, paused_at from pilot_pause_incident order by id desc limit 1")
                .query(Incident.class).optional().orElse(null);
    }

    private Incident requireCurrent(PilotPolicy.Window window, long incidentId) {
        var incident = latest();
        require(window.paused() && incident != null && incident.id() == incidentId, HttpStatus.CONFLICT,
                "Record or select the current paused incident");
        return incident;
    }

    private OffsetDateTime active(PilotPolicy.Window window) {
        require(policy.configured(), HttpStatus.FORBIDDEN, "The local pilot rehearsal is disabled");
        var now = now();
        require(window.active(now.toInstant()), HttpStatus.CONFLICT, "There is no active rehearsal window");
        return now;
    }

    private void requireRole(String actor, String role) {
        require(db.sql("select exists(select 1 from web_account where username = :actor and role = :role)")
                .param("actor", actor).param("role", role).query(Boolean.class).single(), HttpStatus.FORBIDDEN,
                "This action requires the designated staff role");
    }

    private void audit(String actor, String action, OffsetDateTime now) {
        db.sql("insert into pilot_audit(actor, action, occurred_at) values (:actor, :action, :now)")
                .param("actor", actor).param("action", action).param("now", now).update();
    }

    private OffsetDateTime now() { return OffsetDateTime.now(clock).truncatedTo(ChronoUnit.MICROS); }

    private static String text(String reason) {
        require(reason != null && !reason.isBlank() && reason.strip().length() <= 800 && reason.indexOf(0) < 0,
                HttpStatus.BAD_REQUEST, "Enter a synthetic reason of 1–800 characters");
        return reason.strip();
    }

    private static void require(boolean condition, HttpStatus status, String reason) {
        if (!condition) throw new ResponseStatusException(status, reason);
    }

    record Incident(long id, String operator, String reason, OffsetDateTime pausedAt) {}
    record Request(long id, long incidentId, String requester, String reason, OffsetDateTime requestedAt, OffsetDateTime expiresAt,
                   String reviewer, Boolean approved, String decisionReason, OffsetDateTime decidedAt, OffsetDateTime checkedAt) {}
    record Board(boolean configured, boolean active, boolean paused, OffsetDateTime observedAt, Incident incident, List<Request> requests) {}
}
