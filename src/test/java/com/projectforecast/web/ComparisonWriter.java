package com.projectforecast.web;

import com.projectforecast.TradeCommand.Outcome;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionTemplate;

public enum ComparisonWriter {
    ORIGINAL, BATCH, MULTI;

    private static final String INSERT = """
            insert into liquidity_sample (market_id, outcome, slot, observed_at, closed,
                matched_shares, filled_orders, cancelled, bid, ask, bid_shares, ask_shares) values
            """;
    private static final String VALUES = "(?,?,?,?,?,?,?,?,?,?,?,?)";
    private static final String UPDATE = """
             on conflict (market_id, outcome, slot) do update set
                observed_at = excluded.observed_at, closed = excluded.closed,
                matched_shares = excluded.matched_shares, filled_orders = excluded.filled_orders,
                cancelled = excluded.cancelled, bid = excluded.bid, ask = excluded.ask,
                bid_shares = excluded.bid_shares, ask_shares = excluded.ask_shares
             where liquidity_sample.observed_at < ?
            """;

    int persist(LiquidityHistory history, TransactionTemplate tx, JdbcTemplate jdbc,
                MarketLiquidity.Snapshot snapshot, Runnable guard) {
        if (this == ORIGINAL) return history.persist(snapshot, guard);
        var at = snapshot.observedAt().truncatedTo(ChronoUnit.MICROS);
        long bucket = Math.floorDiv(at.toEpochSecond(), LiquidityHistory.SECONDS);
        var start = Instant.ofEpochSecond(bucket * LiquidityHistory.SECONDS).atOffset(ZoneOffset.UTC);
        var rows = new ArrayList<Object[]>();
        var params = new ArrayList<Object>();
        for (var market : snapshot.markets()) {
            var a = market.activity();
            for (var outcome : Outcome.values()) {
                var book = market.books().getOrDefault(outcome.name(),
                        new MarketLiquidity.Book(a.id(), outcome.name(), null, null, 0, 0));
                Object[] row = {a.id(), outcome.name(), Math.floorMod(bucket, 288), at, a.closed(),
                        a.matchedShares(), a.fullOrders() + a.partialOrders(), a.cancelled(),
                        book.bid(), book.ask(), book.bidShares(), book.askShares()};
                if (this == BATCH) {
                    Object[] batch = Arrays.copyOf(row, row.length + 1);
                    batch[row.length] = start;
                    rows.add(batch);
                } else Collections.addAll(params, row);
            }
        }
        int count = snapshot.markets().size() * 2;
        String sql = INSERT + String.join(",", Collections.nCopies(this == BATCH ? 1 : count, VALUES)) + UPDATE;
        params.add(start);
        Object[] arguments = params.toArray();
        return tx.execute(status -> {
            jdbc.execute("set local lock_timeout = '500ms'");
            int written = 0;
            if (count > 0) written = this == BATCH ? Arrays.stream(jdbc.batchUpdate(sql, rows)).sum()
                    : jdbc.update(sql, arguments);
            guard.run();
            return written;
        });
    }
}
