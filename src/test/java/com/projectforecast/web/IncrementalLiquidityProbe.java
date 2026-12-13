package com.projectforecast.web;

import java.time.Clock;
import java.util.function.LongConsumer;

import org.springframework.context.ApplicationContext;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import static org.assertj.core.api.Assertions.assertThat;

/** Measure the operator reader against the original full query in a disposable schema. */
public final class IncrementalLiquidityProbe {
    private final LiquidityDashboard dashboard;
    private final MarketLiquidity report;
    private final LiquidityHistory history;
    private final TransactionTemplate transaction;

    public IncrementalLiquidityProbe(ApplicationContext context, Clock clock) {
        var db = context.getBean(JdbcClient.class);
        var manager = context.getBean(PlatformTransactionManager.class);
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
