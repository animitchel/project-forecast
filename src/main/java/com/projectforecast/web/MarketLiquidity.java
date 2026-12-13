package com.projectforecast.web;

import java.time.Clock;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@Service
@Profile("local-web")
class MarketLiquidity {
    private final JdbcClient db;
    private final Clock clock;

    MarketLiquidity(JdbcClient db, Clock clock) {
        this.db = db;
        this.clock = clock;
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public Snapshot snapshot() {
        var observed = OffsetDateTime.now(clock);
        // Collapse both legs to one row per order before counting orders or measuring waits.
        var activity = activity(observed);
        var books = books(observed);
        return combine(observed, activity, books);
    }

    List<Activity> activity(OffsetDateTime observed) {
        return db.sql(ACTIVITY).param("now", observed).query(Activity.class).list();
    }

    Map<String, Map<String, Book>> books(OffsetDateTime observed) {
        return db.sql(BOOKS).param("now", observed).query(Book.class).list().stream()
                .collect(Collectors.groupingBy(Book::marketId, Collectors.toMap(Book::outcome, Function.identity())));
    }

    static Snapshot combine(OffsetDateTime observed, List<Activity> activity, Map<String, Map<String, Book>> books) {
        return new Snapshot(observed, activity.stream()
                .map(row -> new Market(row, books.getOrDefault(row.id(), Map.of()))).toList());
    }

    static final String ACTIVITY = """
                with markets as (
                    select id, category, question, (closed or closes_at <= :now) as closed
                    from market where publication_state = 'OPEN' and not pilot_only
                ), legs as (
                    select f.market_id, leg.order_id, f.taker_sequence, f.quantity, leg.taker
                    from trade_fill f join markets m on m.id = f.market_id
                    cross join lateral (values (f.maker_sequence, false), (f.taker_sequence, true)) leg(order_id, taker)
                ), execution as (
                    select market_id, order_id, min(taker_sequence) as first_fill, sum(quantity) as executed,
                           count(*) filter (where taker) as fills, sum(quantity) filter (where taker) as volume
                    from legs group by market_id, order_id
                ), orders as (
                    select o.market_id, o.sequence, o.trader_id, o.status, o.quantity, e.executed, e.fills, e.volume,
                           extract(epoch from (first_trade.accepted_at - placed.accepted_at)) as wait_seconds
                    from trade_order o join markets m on m.id = o.market_id
                    join trade_command placed on placed.market_id = o.market_id and placed.sequence = o.sequence
                    left join execution e on e.market_id = o.market_id and e.order_id = o.sequence
                    left join trade_command first_trade on first_trade.market_id = o.market_id
                        and first_trade.sequence = e.first_fill
                )
                select m.id, m.category, m.question, m.closed, count(o.sequence) as accepted,
                       count(distinct o.trader_id) as traders,
                       count(*) filter (where o.status = 'OPEN') as open_orders,
                       count(*) filter (where o.status = 'CANCELLED') as cancelled,
                       count(*) filter (where o.executed = o.quantity) as full_orders,
                       count(*) filter (where o.executed < o.quantity) as partial_orders,
                       coalesce(sum(o.fills), 0) as fills, coalesce(sum(o.volume), 0) as matched_shares,
                       avg(o.wait_seconds) as mean_seconds,
                       percentile_cont(0.5) within group (order by o.wait_seconds) as median_seconds
                from markets m left join orders o on o.market_id = m.id
                group by m.id, m.category, m.question, m.closed order by m.id
                """;

    static final String BOOKS = """
                select m.id as market_id, o.outcome,
                       max(o.price) filter (where o.side = 'BUY') as bid,
                       min(o.price) filter (where o.side = 'SELL') as ask,
                       coalesce(sum(o.remaining) filter (where o.side = 'BUY'), 0) as bid_shares,
                       coalesce(sum(o.remaining) filter (where o.side = 'SELL'), 0) as ask_shares
                from market m join trade_order o on o.market_id = m.id
                where m.publication_state = 'OPEN' and not m.pilot_only and not m.closed
                  and m.closes_at > :now and o.status = 'OPEN'
                group by m.id, o.outcome
                """;

    record Snapshot(OffsetDateTime observedAt, List<Market> markets) {}
    record Market(Activity activity, Map<String, Book> books) {}
    record Activity(String id, String category, String question, boolean closed, long accepted, long traders,
                    long openOrders, long cancelled, long fullOrders, long partialOrders, long fills,
                    long matchedShares, Double meanSeconds, Double medianSeconds) {}
    record Book(String marketId, String outcome, Integer bid, Integer ask, long bidShares, long askShares) {}
}
