package com.projectforecast.web;

import java.time.Clock;
import java.time.OffsetDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.LongConsumer;

import org.springframework.context.ApplicationContext;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import static org.assertj.core.api.Assertions.assertThat;

/** Single reader, one disposable schema. Never shared with the web application. */
public final class IncrementalLiquidityProbe {
    // Scope the existing SQL through outer CTEs. Keep its exact median and fill semantics.
    private static final String SCOPED = """
            with trade_fill as (select * from trade_fill where market_id in (:ids)),
                 trade_order as (select * from trade_order where market_id in (:ids)),
                 market as (select * from market where id in (:ids))
            select * from (
            """ + MarketLiquidity.ACTIVITY + ") scoped";

    private record Version(String id, long sequence, String question, String category, boolean closed) {}
    private record Entry(Version version, MarketLiquidity.Activity activity) {}
    private record Result(Map<String, Entry> next, MarketLiquidity.Snapshot snapshot, int misses) {}

    private final JdbcClient db;
    private final Clock clock;
    private final MarketLiquidity report;
    private final TransactionTemplate transaction;
    private Map<String, Entry> previous = Map.of();

    public IncrementalLiquidityProbe(ApplicationContext context, Clock clock) {
        this.clock = clock;
        db = context.getBean(JdbcClient.class);
        report = new MarketLiquidity(db, clock);
        transaction = new TransactionTemplate(context.getBean(PlatformTransactionManager.class));
        transaction.setReadOnly(true);
        transaction.setIsolationLevel(TransactionDefinition.ISOLATION_REPEATABLE_READ);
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
            var rows = next.isEmpty() ? report.activity(now) : db.sql(SCOPED)
                    .param("now", now).param("ids", List.copyOf(changed.keySet()))
                    .query(MarketLiquidity.Activity.class).list();
            for (var row : rows) next.put(row.id(), new Entry(changed.get(row.id()), row));
        }
        var activity = versions.stream().map(v -> next.get(v.id()).activity()).toList();
        return new Result(next, MarketLiquidity.combine(now, activity, report.books(now)), changed.size());
    }

    private Result read(LongConsumer duration) {
        long start = System.nanoTime();
        var result = transaction.execute(status -> refresh());
        previous = result.next();
        duration.accept(System.nanoTime() - start);
        return result;
    }

    public void observe(LongConsumer duration) {
        var result = read(duration);
        for (var market : result.snapshot().markets()) {
            // Concurrent benchmark orders are all single-share and before cutoff.
            long depth = market.books().values().stream().mapToLong(b -> b.bidShares() + b.askShares()).sum();
            assertThat(depth).isEqualTo(market.activity().openOrders());
        }
    }

    /** Only compare across transactions with a fixed clock and quiescent writers. */
    public int verify() {
        var result = read(ignored -> {});
        assertThat(result.snapshot()).isEqualTo(transaction.execute(status -> report.snapshot()));
        return result.misses();
    }

    public void compare(String market, int count, LongConsumer full, LongConsumer unchanged, LongConsumer single) {
        verify();
        assertThat(previous).containsKey(market);
        for (int i = 0; i < count; i++) {
            long start = System.nanoTime();
            var expected = transaction.execute(status -> report.snapshot());
            full.accept(System.nanoTime() - start);
            var hit = read(unchanged);
            assertThat(hit.misses()).isZero();
            assertThat(hit.snapshot()).isEqualTo(expected);
            // Force the same single-market miss each time without changing trading history.
            previous.remove(market);
            var miss = read(single);
            assertThat(miss.misses()).isOne();
            assertThat(miss.snapshot()).isEqualTo(expected);
        }
    }
}
