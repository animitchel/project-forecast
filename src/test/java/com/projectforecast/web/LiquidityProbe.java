package com.projectforecast.web;

import java.time.Clock;
import java.util.function.LongConsumer;

import org.springframework.context.ApplicationContext;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import static org.assertj.core.api.Assertions.assertThat;

/** Exercise the operator query without starting a web server or creating staff accounts. */
public final class LiquidityProbe {
    private final MarketLiquidity report;
    private final TransactionTemplate transaction;

    public LiquidityProbe(ApplicationContext context, Clock clock) {
        report = new MarketLiquidity(context.getBean(JdbcClient.class), clock);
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
}
