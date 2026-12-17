package com.projectforecast.web;

import java.time.Clock;
import java.time.OffsetDateTime;
import java.util.List;

import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.projectforecast.TradeCommand.Outcome;

@RestController
@Profile("local-web")
class LiquidityHistory {
    static final int SECONDS = 300;
    private static final int SLOTS = 288;
    private final Clock clock;
    private final JdbcClient db;
    private final LiquidityDashboard dashboard;
    private final TransactionTemplate write;

    LiquidityHistory(Clock clock, JdbcClient db, LiquidityDashboard dashboard, PlatformTransactionManager manager) {
        this.clock = clock;
        this.db = db;
        this.dashboard = dashboard;
        this.write = new TransactionTemplate(manager);
    }

    record Sample(OffsetDateTime observedAt, boolean closed, long matchedShares, long filledOrders,
                  long cancelled, Integer bid, Integer ask, long bidShares, long askShares) {}
    record History(long endBucket, int intervalSeconds, List<Sample> samples, LiquidityHealth health) {}

    @GetMapping("/api/staff/market-liquidity/history")
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public History history(@RequestParam String market, @RequestParam Outcome outcome) {
        var now = OffsetDateTime.now(clock);
        long end = Math.floorDiv(now.toEpochSecond(), SECONDS);
        var start = java.time.Instant.ofEpochSecond((end - SLOTS + 1) * SECONDS).atOffset(java.time.ZoneOffset.UTC);
        var rows = db.sql("""
                select s.observed_at, s.closed, s.matched_shares, s.filled_orders, s.cancelled,
                       s.bid, s.ask, s.bid_shares, s.ask_shares
                from liquidity_sample s join market m on s.market_id = m.id
                where m.id = :id and m.publication_state = 'OPEN' and not m.pilot_only
                  and s.outcome = :outcome and s.observed_at between :start and :now
                order by s.observed_at
                """).param("id", market).param("outcome", outcome.name()).param("start", start)
                .param("now", now).query(Sample.class).list();
        boolean closed = db.sql("""
                select closed or closes_at <= :now from market
                where id = :id and publication_state = 'OPEN' and not pilot_only
                """).param("now", now).param("id", market).query(Boolean.class).optional().orElse(false);
        return new History(end, SECONDS, rows, LiquidityHealth.assess(rows, now, closed));
    }

    void capture() {
        persist(snapshot(), () -> {});
    }

    MarketLiquidity.Snapshot snapshot() {
        return dashboard.snapshot();
    }

    int persist(MarketLiquidity.Snapshot snapshot, Runnable beforeCommit) {
        long bucket = Math.floorDiv(snapshot.observedAt().toEpochSecond(), SECONDS);
        var start = java.time.Instant.ofEpochSecond(bucket * SECONDS).atOffset(java.time.ZoneOffset.UTC);
        return write.execute(status -> {
            int written = 0;
            db.sql("set local lock_timeout = '500ms'").update();
            for (var market : snapshot.markets()) {
                var a = market.activity();
                for (var outcome : Outcome.values()) {
                    var book = market.books().getOrDefault(outcome.name(),
                            new MarketLiquidity.Book(a.id(), outcome.name(), null, null, 0, 0));
                    written += db.sql("""
                            insert into liquidity_sample (market_id, outcome, slot, observed_at, closed,
                                matched_shares, filled_orders, cancelled, bid, ask, bid_shares, ask_shares)
                            values (:id, :outcome, :slot, :at, :closed, :volume, :filled, :cancelled,
                                :bid, :ask, :buys, :sells)
                            on conflict (market_id, outcome, slot) do update set
                                observed_at = excluded.observed_at, closed = excluded.closed,
                                matched_shares = excluded.matched_shares, filled_orders = excluded.filled_orders,
                                cancelled = excluded.cancelled, bid = excluded.bid, ask = excluded.ask,
                                bid_shares = excluded.bid_shares, ask_shares = excluded.ask_shares
                            where liquidity_sample.observed_at < :start
                            """).param("id", a.id()).param("outcome", outcome.name())
                            .param("slot", Math.floorMod(bucket, SLOTS)).param("at", snapshot.observedAt().truncatedTo(java.time.temporal.ChronoUnit.MICROS))
                            .param("start", start).param("closed", a.closed()).param("volume", a.matchedShares())
                            .param("filled", a.fullOrders() + a.partialOrders()).param("cancelled", a.cancelled())
                            .param("bid", book.bid()).param("ask", book.ask())
                            .param("buys", book.bidShares()).param("sells", book.askShares()).update();
                }
            }
            beforeCommit.run();
            return written;
        });
    }
}
