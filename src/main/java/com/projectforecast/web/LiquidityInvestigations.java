package com.projectforecast.web;

import java.security.Principal;
import java.time.Clock;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Objects;

import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
@Profile("local-web")
@RequestMapping("/api/staff/liquidity-investigations")
class LiquidityInvestigations {
    record Case(long id, String marketId, String question, String category, String outcome, String side,
                String kind, String priority, OffsetDateTime openedAt, OffsetDateTime acknowledgedAt,
                OffsetDateTime resolvedAt, OffsetDateTime clearedAt, String reason, String evidence,
                String status, String classification, int revision) {}
    record Review(int revision, String action, String operatorName, OffsetDateTime recordedAt,
                  String classification, String source, String rationale, Long relatedId) {}
    record Change(int revision, String action, String classification, String source, String rationale, Long relatedId) {}
    record Detail(Case incident, List<Review> reviews, InvestigationEvidence.Window window) {}

    private final JdbcClient db;
    private final Clock clock;

    LiquidityInvestigations(JdbcClient db, Clock clock) {
        this.db = db;
        this.clock = clock;
    }

    private Case incident(long id) {
        return db.sql("select * from liquidity_investigation where id = ?").param(id).query(Case.class)
                .optional().orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
    }

    @GetMapping("/{id}")
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ, timeout = 10)
    public Detail detail(@PathVariable long id) {
        var item = incident(id);
        var reviews = db.sql("select * from liquidity_review where alert_id = ? order by revision")
                .param(id).query(Review.class).list();
        return new Detail(item, reviews, InvestigationEvidence.read(db, item, OffsetDateTime.now(clock)));
    }

    @PostMapping("/{id}/actions")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Transactional(timeout = 10)
    public void record(@PathVariable long id, @RequestBody Change change, Principal actor) {
        String username = actor.getName();
        if (!db.sql("select exists(select 1 from web_account where username = ? and role = 'PILOT_OPERATOR')")
                .param(username).query(Boolean.class).single()) throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        // Serialize only this episode. Read the latest committed revision after acquiring the lock.
        db.sql("""
                select a.id from liquidity_alert a join market m on a.market_id = m.id
                where a.id = ? and m.publication_state = 'OPEN' and not m.pilot_only for update of a
                """).param(id).query(Long.class).optional().orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
        var item = incident(id);
        if (change.revision() < 0 || change.action() == null) throw invalid();
        if (change.revision() < item.revision()) {
            var prior = db.sql("select * from liquidity_review where alert_id = ? and revision = ?")
                    .params(id, change.revision() + 1).query(Review.class).single();
            if (prior.operatorName().equals(username) && change.equals(new Change(prior.revision() - 1,
                    prior.action(), prior.classification(), prior.source(), prior.rationale(), prior.relatedId()))) return;
            throw conflict();
        }
        if (item.revision() != change.revision()) throw conflict();
        boolean finding = "FINDING".equals(change.action()) || "CORRECTION".equals(change.action());
        boolean valid = switch (change.action()) {
            case "ACKNOWLEDGE" -> item.acknowledgedAt() == null;
            case "FINDING" -> item.acknowledgedAt() != null && item.resolvedAt() == null;
            case "COMPLETE" -> item.classification() != null && item.resolvedAt() == null;
            case "CORRECTION" -> item.resolvedAt() != null;
            default -> throw invalid();
        };
        if (!valid) throw conflict();
        if (finding) {
            if (change.classification() == null || !List.of("CONFIRMED", "FALSE_POSITIVE", "EXPECTED",
                    "INSUFFICIENT", "DUPLICATE").contains(change.classification())
                    || change.source() == null || !List.of("OPENING", "EXECUTIONS", "SAMPLES", "GAP").contains(change.source())
                    || ("OPENING".equals(change.source()) && item.evidence() == null)
                    || change.rationale() == null || change.rationale().isBlank() || change.rationale().length() > 500
                    || change.rationale().chars().anyMatch(Character::isISOControl)
                    || "DUPLICATE".equals(change.classification()) != (change.relatedId() != null)) throw invalid();
            if (change.source().equals("EXECUTIONS") || change.source().equals("SAMPLES")) {
                var window = InvestigationEvidence.read(db, item, OffsetDateTime.now(clock));
                if (change.source().equals("EXECUTIONS") ? window.commands().isEmpty()
                        : window.samples().stream().noneMatch(InvestigationEvidence.Event::observed)) throw invalid();
            }
            if (change.relatedId() != null && (change.relatedId() >= id
                    || !incident(change.relatedId()).marketId().equals(item.marketId()))) throw invalid();
        } else if (change.classification() != null || change.source() != null || change.rationale() != null
                || change.relatedId() != null) throw invalid();

        var now = OffsetDateTime.now(clock);
        if (now.isBefore(item.openedAt()) || db.sql("""
                select exists(select 1 from liquidity_review where alert_id = ? and recorded_at > ?)
                """).params(id, now).query(Boolean.class).single()) throw conflict();
        db.sql("""
                insert into liquidity_review(alert_id, revision, action, operator_name, recorded_at,
                                             classification, source, rationale, related_id)
                values (?, ?, ?, ?, ?, ?, ?, ?, ?)
                """).params(id, item.revision() + 1, change.action(), username, now, change.classification(),
                        change.source(), change.rationale(), change.relatedId()).update();
    }

    private static ResponseStatusException invalid() {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, "Check the classification, evidence and rationale.");
    }

    private static ResponseStatusException conflict() {
        return new ResponseStatusException(HttpStatus.CONFLICT, "Refresh the investigation before continuing.");
    }
}
