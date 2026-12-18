package com.projectforecast.web;

import com.projectforecast.SamplingTimings;
import java.time.Clock;
import java.util.function.LongConsumer;

import org.springframework.context.ApplicationContext;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import static org.assertj.core.api.Assertions.assertThat;

/** Measure the operator reader against the original full query in a disposable schema. */
public final class IncrementalLiquidityProbe {
    private final JdbcTemplate jdbc;
    private final Clock clock;
    private final JdbcClient db;
    private final TransactionTemplate preflight;
    private final LiquidityDashboard dashboard;
    private final MarketLiquidity report;
    private final LiquidityHistory history;
    private final TransactionTemplate transaction;

    public IncrementalLiquidityProbe(ApplicationContext context, Clock clock) {
        jdbc = context.getBean(JdbcTemplate.class);
        this.clock = clock;
        db = context.getBean(JdbcClient.class);
        var manager = context.getBean(PlatformTransactionManager.class);
        preflight = new TransactionTemplate(manager);
        report = new MarketLiquidity(db, clock);
        dashboard = new LiquidityDashboard(db, clock, report, manager);
        history = new LiquidityHistory(clock, db, dashboard, manager);
        transaction = new TransactionTemplate(manager);
        transaction.setReadOnly(true);
        transaction.setIsolationLevel(TransactionDefinition.ISOLATION_REPEATABLE_READ);
    }

    private LiquidityDashboard.Refresh read(LongConsumer duration) {
        long start = System.nanoTime();
        var result = dashboard.read();
        duration.accept(System.nanoTime() - start);
        return result;
    }

    public void capture(LongConsumer duration) {
        long start = System.nanoTime();
        history.capture();
        duration.accept(System.nanoTime() - start);
    }

    public enum Strategy { ONCE, RETRY, NOWAIT }
    public record Trial(boolean committed, int retries, String failure, int rows, long millis) {}

    public int persist(ComparisonWriter writer, SamplingTimings timings, Runnable guard) {
        var snapshot = timings.time("snapshot", history::snapshot);
        return timings.time("write", () -> writer.persist(history, preflight, jdbc, snapshot, guard));
    }

    public Trial compareWriter(ComparisonWriter writer, SamplingTimings timings, boolean retry) {
        var result = SamplingCapture.run(clock, clock.instant(), retry,
                () -> timings.time("snapshot", history::snapshot),
                (snapshot, guard) -> timings.time("write",
                        () -> writer.persist(history, preflight, jdbc, snapshot, guard)));
        return new Trial(result.committed(), result.retries(), String.valueOf(result.failure()),
                result.written(), result.durationMs());
    }

    public Trial sample(Strategy strategy) {
        var result = SamplingCapture.run(clock, clock.instant(), strategy != Strategy.ONCE, history::snapshot,
                (snapshot, guard) -> {
                    if (strategy != Strategy.NOWAIT) return history.persist(snapshot, guard);
                    return preflight.execute(status -> {
                        db.sql("""
                                select id from market where publication_state='OPEN' and not pilot_only
                                order by id for key share nowait
                                """).query(String.class).list();
                        return history.persist(snapshot, guard);
                    });
                });
        return new Trial(result.committed(), result.retries(), String.valueOf(result.failure()),
                result.written(), result.durationMs());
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
        for (int i = 0; i < count; i++) {
            long start = System.nanoTime();
            var expected = transaction.execute(status -> report.snapshot());
            full.accept(System.nanoTime() - start);
            var hit = read(unchanged);
            assertThat(hit.misses()).isZero();
            assertThat(hit.snapshot()).isEqualTo(expected);
            // Force the same single-market miss each time without changing trading history.
            dashboard.invalidate(market);
            var miss = read(single);
            assertThat(miss.misses()).isOne();
            assertThat(miss.snapshot()).isEqualTo(expected);
        }
    }
}
