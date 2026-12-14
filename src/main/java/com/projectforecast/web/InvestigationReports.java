package com.projectforecast.web;

import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.HashMap;
import java.util.List;

import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
@Profile("local-web")
class InvestigationReports {
    record Filter(LocalDate from, LocalDate to, String market, String category, String kind, String priority,
                  String status, String classification, Long before) {}
    record Summary(long total, long investigating, long completed, long confirmed, long falsePositive,
                   long expected, long insufficient, long duplicates, long missingEvidence,
                   Long medianAckSeconds, Long medianReviewSeconds) {}
    record Report(Summary summary, List<LiquidityInvestigations.Case> entries, Long nextBefore) {}

    private final JdbcClient db;

    InvestigationReports(JdbcClient db) {
        this.db = db;
    }

    @GetMapping("/api/staff/liquidity-investigations")
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ, timeout = 10)
    public Report report(@ModelAttribute Filter filter) {
        if (filter.from() != null && filter.to() != null && filter.from().isAfter(filter.to()))
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Check the opening dates.");
        StringBuilder selection = new StringBuilder(" from liquidity_investigation where true");
        var params = new HashMap<String, Object>();
        if (filter.from() != null) {
            selection.append(" and opened_at >= :start");
            params.put("start", filter.from().atStartOfDay().atOffset(ZoneOffset.UTC));
        }
        if (filter.to() != null) {
            selection.append(" and opened_at < :end");
            params.put("end", filter.to().plusDays(1).atStartOfDay().atOffset(ZoneOffset.UTC));
        }
        if (filter.market() != null) {
            selection.append(" and (market_id = :market or position(lower(:market) in lower(question)) > 0)");
            params.put("market", filter.market());
        }
        // All column names are fixed here. Bind all filter values separately.
        params.put("category", filter.category());
        params.put("kind", filter.kind());
        params.put("priority", filter.priority());
        params.put("status", filter.status());
        params.put("classification", filter.classification());
        params.values().removeIf(java.util.Objects::isNull);
        for (String key : List.of("category", "kind", "priority", "status", "classification")) {
            if (params.containsKey(key)) selection.append(" and ").append(key).append(" = :").append(key);
        }
        var summary = db.sql("""
                select count(*) as total, count(*) filter (where status = 'INVESTIGATING') as investigating,
                       count(resolved_at) as completed,
                       count(*) filter (where classification = 'CONFIRMED') as confirmed,
                       count(*) filter (where classification = 'FALSE_POSITIVE') as false_positive,
                       count(*) filter (where classification = 'EXPECTED') as expected,
                       count(*) filter (where classification = 'INSUFFICIENT') as insufficient,
                       count(*) filter (where classification = 'DUPLICATE') as duplicates,
                       count(*) filter (where evidence is null) as missing_evidence,
                       percentile_disc(0.5) within group (order by floor(extract(epoch from acknowledged_at - opened_at))::bigint)
                           as median_ack_seconds,
                       percentile_disc(0.5) within group (order by floor(extract(epoch from resolved_at - acknowledged_at))::bigint)
                           as median_review_seconds
                """ + selection).params(params).query(Summary.class).single();
        if (filter.before() != null) {
            selection.append(" and id < :before");
            params.put("before", filter.before());
        }
        var rows = db.sql("select *" + selection + " order by id desc limit 21").params(params)
                .query(LiquidityInvestigations.Case.class).list();
        return new Report(summary, rows.stream().limit(20).toList(), rows.size() > 20 ? rows.get(19).id() : null);
    }
}
