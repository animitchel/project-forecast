package com.projectforecast.web;

import java.time.Clock;
import java.time.OffsetDateTime;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;

import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
@Profile("local-web")
class StaffMarkets {
    enum Category { POLITICS, SPORTS, ENTERTAINMENT, ECONOMICS }
    enum Step {
        REVIEWED("DRAFT"), OPEN("REVIEWED");

        private final String previous;

        Step(String previous) {
            this.previous = previous;
        }
    }

    private final JdbcClient db;
    private final Clock clock;

    StaffMarkets(JdbcClient db, Clock clock) {
        this.db = db;
        this.clock = clock;
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public Board board() {
        List<Market> markets = db.sql("""
                select m.id, m.category, m.question, m.closes_at,
                    m.closed, m.publication_state as state, a.actor as author, r.version, r.evidence_source, r.rule_text,
                    t.fallback_source, t.evidence_deadline
                from staff_market_audit a join market m on m.id = a.market_id
                join market_rule r on r.market_id = m.id
                left join resolution_terms t on t.market_id = m.id
                where a.state = 'DRAFT'
                order by a.occurred_at desc, m.id desc
                """).query(Market.class).list();
        List<Audit> audit = db.sql("""
                select market_id, state, actor, occurred_at from staff_market_audit
                order by occurred_at, market_id, case state when 'DRAFT' then 1 when 'REVIEWED' then 2 else 3 end
                """).query(Audit.class).list();
        return new Board(markets, audit);
    }

    @Transactional
    public String draft(String actor, Draft request) {
        String question = field(request.question(), 240, "Question");
        String source = field(request.evidenceSource(), 240, "Evidence source");
        String fallback = field(request.fallbackSource(), 240, "Fallback source");
        String rules = field(request.ruleText(), 4000, "Market rules");
        OffsetDateTime now = now();
        if (request.category() == null || request.closesAt() == null || !request.closesAt().isAfter(now)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Choose a category and a future cutoff");
        }
        if (source.equalsIgnoreCase(fallback) || request.evidenceDeadline() == null
                || !request.evidenceDeadline().truncatedTo(ChronoUnit.MICROS)
                .isAfter(request.closesAt().truncatedTo(ChronoUnit.MICROS))) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Use a distinct fallback and an evidence deadline after cutoff");
        }
        String id = "simulation-" + UUID.randomUUID();
        db.sql("""
                insert into market (id, category, question, closes_at, publication_state)
                values (:id, :category, :question, :cutoff, 'DRAFT')
                """).param("id", id).param("category", request.category().name()).param("question", question)
                .param("cutoff", request.closesAt()).update();
        db.sql("insert into credit_account (id) values (:id)").param("id", "collateral/" + id).update();
        db.sql("""
                insert into market_rule (market_id, evidence_source, rule_text)
                values (:id, :source, :rules)
                """).param("id", id).param("source", source).param("rules", rules).update();
        db.sql("""
                insert into resolution_terms(market_id, fallback_source, evidence_deadline) values (:id, :source, :deadline)
                """).param("id", id).param("source", fallback).param("deadline", request.evidenceDeadline()).update();
        audit(id, "DRAFT", actor, now);
        return id;
    }

    @Transactional
    public String move(String id, Step next, String actor) {
        var current = db.sql("""
                select m.publication_state as state, m.closes_at, a.actor as author,
                    exists(select 1 from resolution_terms t where t.market_id = m.id) as has_terms
                from market m join staff_market_audit a on a.market_id = m.id and a.state = 'DRAFT'
                where m.id = :id for update of m
                """).param("id", id).query(CurrentStage.class).optional()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Staff market not found"));
        if (actor.equals(current.author())) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "A separate staff member must review this market");
        }
        OffsetDateTime now = now();
        if (!current.state().equals(next.previous) || !current.closesAt().isAfter(now)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "The market is at the wrong stage or past its cutoff");
        }
        if (!current.hasTerms()) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Create a new draft with published resolution terms");
        }
        db.sql("update market set publication_state = :state where id = :id")
                .param("state", next.name()).param("id", id).update();
        audit(id, next.name(), actor, now);
        return next.name();
    }

    private void audit(String id, String state, String actor, OffsetDateTime now) {
        db.sql("""
                insert into staff_market_audit (market_id, state, actor, occurred_at)
                values (:id, :state, :actor, :now)
                """).param("id", id).param("state", state).param("actor", actor).param("now", now).update();
    }

    private OffsetDateTime now() {
        return OffsetDateTime.now(clock).truncatedTo(ChronoUnit.MICROS);
    }

    private static String field(String value, int maximum, String name) {
        if (value == null || value.isBlank() || value.strip().length() > maximum || value.indexOf(0) >= 0) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, name + " must contain 1–" + maximum + " characters");
        }
        return value.strip();
    }

    record Draft(String question, Category category, OffsetDateTime closesAt, String evidenceSource, String ruleText,
                 String fallbackSource, OffsetDateTime evidenceDeadline) {}
    record Board(List<Market> markets, List<Audit> audit) {}
    record Market(String id, String category, String question, OffsetDateTime closesAt, boolean closed, String state,
                  String author, int version, String evidenceSource, String ruleText, String fallbackSource,
                  OffsetDateTime evidenceDeadline) {}
    record Audit(String marketId, String state, String actor, OffsetDateTime occurredAt) {}
    private record CurrentStage(String state, OffsetDateTime closesAt, String author, boolean hasTerms) {}
}
