package com.projectforecast.web;

import java.time.Clock;
import java.time.OffsetDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.springframework.context.annotation.Profile;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.DataRetrievalFailureException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

/** One reader per local application. The monitor is acquired before borrowing a connection. */
@Service
@Profile("local-web")
final class LiquidityDashboard {
    // Scope the existing SQL through outer CTEs. Keep its exact median and fill semantics.
    private static final String SCOPED = """
            with trade_fill as (select * from trade_fill where market_id in (:ids)),
                 trade_order as (select * from trade_order where market_id in (:ids))
            select * from (
            """ + MarketLiquidity.ACTIVITY + ") scoped where scoped.id in (:ids)";

    private record Version(String id, long sequence, String question, String category, boolean closed) {}
    private record Entry(Version version, MarketLiquidity.Activity activity) {}
    private record Result(Map<String, Entry> next, Refresh refresh) {}

    record Refresh(MarketLiquidity.Snapshot snapshot, int misses) {}

    private final JdbcClient db;
    private final Clock clock;
    private final MarketLiquidity report;
    private final TransactionTemplate transaction;
    private Map<String, Entry> previous = Map.of();

    LiquidityDashboard(JdbcClient db, Clock clock, MarketLiquidity report, PlatformTransactionManager manager) {
        this.clock = clock;
        this.db = db;
        this.report = report;
        transaction = new TransactionTemplate(manager);
        transaction.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        transaction.setReadOnly(true);
        transaction.setIsolationLevel(TransactionDefinition.ISOLATION_REPEATABLE_READ);
    }

    MarketLiquidity.Snapshot snapshot() {
        return read().snapshot();
    }

    synchronized void invalidate(String market) {
        if (previous.containsKey(market)) {
            var copy = new HashMap<>(previous);
            copy.remove(market);
            previous = Map.copyOf(copy);
        }
    }

    synchronized Refresh read() {
        try {
            var result = transaction.execute(status -> refresh());
            previous = result.next();
            return result.refresh();
        } catch (DataAccessException failure) {
            previous = Map.of();
            // A failed statement can abort the entire transaction. Retry only after rollback.
            System.getLogger(LiquidityDashboard.class.getName()).log(System.Logger.Level.WARNING,
                    "Incremental liquidity read failed. Retrying the full report.");
            var full = transaction.execute(status -> report.snapshot());
            return new Refresh(full, full.markets().size());
        }
    }

    private List<MarketLiquidity.Activity> scoped(OffsetDateTime now, List<String> ids) {
        return db.sql(SCOPED).param("now", now).param("ids", ids).query(MarketLiquidity.Activity.class).list();
    }

    private Result refresh() {
        var now = OffsetDateTime.now(clock);
        var versions = db.sql("""
                select id, sequence, question, category, (closed or closes_at <= :now) as closed
                from market where publication_state = 'OPEN' and not pilot_only order by id
                """).param("now", now).query(Version.class).list();
        var next = new HashMap<String, Entry>();
        var changed = new HashMap<String, Version>();
        for (var version : versions) {
            var prior = previous.get(version.id());
            if (prior != null && prior.version().equals(version)) next.put(version.id(), prior);
            else changed.put(version.id(), version);
        }
        if (!changed.isEmpty()) {
            // Bound the number of SQL parameters during large bursts.
            boolean rebuild = next.isEmpty() || changed.size() > 512;
            if (rebuild) {
                next.clear();
                for (var version : versions) changed.put(version.id(), version);
            }
            var rows = rebuild ? report.activity(now) : scoped(now, List.copyOf(changed.keySet()));
            for (var row : rows) {
                var version = changed.get(row.id());
                if (version == null || next.putIfAbsent(row.id(), new Entry(version, row)) != null) {
                    throw new DataRetrievalFailureException("Unexpected liquidity activity row");
                }
            }
            if (next.size() != versions.size()) {
                throw new DataRetrievalFailureException("Incomplete liquidity activity");
            }
        }
        var activity = versions.stream().map(v -> next.get(v.id()).activity()).toList();
        var snapshot = MarketLiquidity.combine(now, activity, report.books(now));
        return new Result(Map.copyOf(next), new Refresh(snapshot, changed.size()));
    }
}
