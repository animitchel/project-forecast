package com.projectforecast.web;

import java.time.Clock;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.function.LongConsumer;

import org.springframework.context.ApplicationContext;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import static org.assertj.core.api.Assertions.assertThat;

/** Exercise the operator query without starting a web server or creating staff accounts. */
public final class LiquidityProbe {
    private final JdbcClient db;
    private final Clock clock;
    private final MarketLiquidity report;
    private final TransactionTemplate transaction;

    public LiquidityProbe(ApplicationContext context, Clock clock) {
        this.clock = clock;
        db = context.getBean(JdbcClient.class);
        report = new MarketLiquidity(db, clock);
        transaction = new TransactionTemplate(context.getBean(PlatformTransactionManager.class));
        transaction.setReadOnly(true);
        transaction.setIsolationLevel(TransactionDefinition.ISOLATION_REPEATABLE_READ);
    }

    public record Totals(long orders, long open, long executedOrders, long fills, long shares) {}

    public Totals read(LongConsumer timing) {
        long start = System.nanoTime();
        var snapshot = transaction.execute(status -> report.snapshot());
        timing.accept(System.nanoTime() - start);
        long orders = 0, open = 0, executed = 0, fills = 0, shares = 0;
        for (var market : snapshot.markets()) {
            var a = market.activity();
            // All benchmark orders except the sweep taker are single-share orders.
            assertThat(a.fills()).isEqualTo(a.matchedShares());
            assertThat(a.accepted()).isEqualTo(a.openOrders() + a.cancelled() + a.fullOrders());
            long depth = market.books().values().stream().mapToLong(b -> b.bidShares() + b.askShares()).sum();
            assertThat(depth).isEqualTo(a.openOrders());
            orders += a.accepted();
            open += a.openOrders();
            executed += a.fullOrders() + a.partialOrders();
            fills += a.fills();
            shares += a.matchedShares();
        }
        return new Totals(orders, open, executed, fills, shares);
    }

    public record Timing(long begin, long activity, long books, long assembly, long total) {}

    /** Fixed clock and quiescent fixture only. Keep assertions outside the measured transaction. */
    public List<Timing> profile(int count, String phase) {
        var expected = transaction.execute(status -> report.snapshot());
        var samples = new ArrayList<Timing>();
        for (int i = 0; i < count; i++) {
            long start = System.nanoTime();
            record Read(MarketLiquidity.Snapshot snapshot, long begin, long activity, long books, long end) {}
            var read = transaction.execute(status -> {
                long begin = System.nanoTime();
                var now = OffsetDateTime.now(clock);
                var activity = report.activity(now);
                long first = System.nanoTime();
                var books = report.books(now);
                long second = System.nanoTime();
                var snapshot = MarketLiquidity.combine(now, activity, books);
                return new Read(snapshot, begin, first, second, System.nanoTime());
            });
            long elapsed = System.nanoTime() - start;
            assertThat(read.snapshot()).isEqualTo(expected);
            samples.add(new Timing(read.begin() - start, read.activity() - read.begin(),
                    read.books() - read.activity(), read.end() - read.books(), elapsed));
        }
        explain(phase, "activity", MarketLiquidity.ACTIVITY);
        explain(phase, "books", MarketLiquidity.BOOKS);
        return samples;
    }

    private void explain(String phase, String query, String sql) {
        var lines = transaction.execute(status -> db.sql("EXPLAIN (ANALYZE, BUFFERS, SETTINGS) " + sql)
                .param("now", OffsetDateTime.now(clock)).query(String.class).list());
        for (String line : lines) {
            if (line.contains("actual time=") || line.contains("Buffers:") || line.contains("Execution Time:")
                    || line.contains("Rows Removed") || line.contains("Sort Method:")) {
                System.out.println("PLAN " + phase + " " + query + " " + line);
            }
        }
    }
}
