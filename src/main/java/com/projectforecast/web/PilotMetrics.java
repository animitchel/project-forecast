package com.projectforecast.web;

import java.time.Clock;
import java.time.OffsetDateTime;

import com.projectforecast.PilotPolicy;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

/** Aggregate observations over synthetic records; not an approval or eligibility decision. */
@Service
@Profile("local-web")
class PilotMetrics {
    private final JdbcClient db;
    private final PilotPolicy policy;
    private final Clock clock;

    PilotMetrics(JdbcClient db, PilotPolicy policy, Clock clock) {
        this.db = db;
        this.policy = policy;
        this.clock = clock;
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public Snapshot snapshot() {
        if (!policy.configured()) return new Snapshot("DISABLED", null, null, null, null, null);
        var window = policy.status();
        if (window.startsAt() == null) return new Snapshot("NOT_STARTED", null, null, null, null, null);
        var observed = OffsetDateTime.now(clock);
        var trading = db.sql("""
                with cohort as (
                    select trader_id, accepted_at from pilot_member
                    where accepted_at >= :starts and accepted_at < :ends and accepted_at <= :observed
                ), orders as (
                    select o.sequence, o.trader_id, o.status, c.accepted_at
                    from trade_order o join cohort m on m.trader_id = o.trader_id
                    join trade_command c on c.market_id = o.market_id and c.sequence = o.sequence
                    where o.market_id = :market and c.operation = 'ORDER'
                        and c.accepted_at >= m.accepted_at and c.accepted_at < :ends and c.accepted_at <= :observed
                ), fills as (
                    select maker.trader_id as maker, taker.trader_id as taker, taker.accepted_at as filled_at, f.quantity
                    from trade_fill f join orders maker on maker.sequence = f.maker_sequence
                    join orders taker on taker.sequence = f.taker_sequence
                    where f.market_id = :market
                ), first_orders as (
                    select trader_id, min(accepted_at) as first_at from orders group by trader_id
                ), participants as (
                    select maker as trader_id, filled_at from fills
                    union all select taker, filled_at from fills
                ), first_fills as (
                    select trader_id, min(filled_at) as first_at from participants group by trader_id
                )
                select (select count(*) from cohort) as enrolled,
                    (select count(*) from first_orders) as ordering_participants,
                    (select count(*) from first_fills) as filled_participants,
                    (select percentile_cont(0.5) within group (order by extract(epoch from (f.first_at - o.first_at)))
                        from first_fills f join first_orders o using (trader_id)) as median_first_fill_seconds,
                    count(*) as accepted_orders,
                    count(*) filter (where status = 'OPEN') as open_orders,
                    count(*) filter (where status = 'FILLED') as filled_orders,
                    count(*) filter (where status = 'CANCELLED') as cancelled_orders,
                    (select count(*) from fills) as fills,
                    (select coalesce(sum(quantity), 0)::bigint from fills) as matched_shares
                from orders
                """).param("market", PilotPolicy.MARKET).param("starts", window.startsAt())
                .param("ends", window.endsAt()).param("observed", observed).query(Trading.class).single();
        var support = db.sql("""
                select count(*) as total_cases,
                    count(*) filter (where r.case_id is null) as open_cases,
                    count(r.case_id) as closed_cases,
                    percentile_cont(0.5) within group (order by extract(epoch from (r.closed_at - c.opened_at)))
                        as median_reply_seconds
                from pilot_support_case c join pilot_member m on m.trader_id = c.trader_id
                left join pilot_support_reply r on r.case_id = c.id and r.closed_at <= :observed
                where m.accepted_at >= :starts and m.accepted_at < :ends and m.accepted_at <= :observed
                    and c.opened_at >= m.accepted_at and c.opened_at <= :observed
                """).param("starts", window.startsAt()).param("ends", window.endsAt())
                .param("observed", observed).query(Support.class).single();
        return new Snapshot("AVAILABLE", window.startsAt(), window.endsAt(), observed, trading, support);
    }

    // Timing measurements are in seconds (including fractional seconds); credits and shares remain integers.
    record Trading(long enrolled, long orderingParticipants, long filledParticipants, Double medianFirstFillSeconds,
                   long acceptedOrders, long openOrders, long filledOrders, long cancelledOrders, long fills, long matchedShares) {}
    record Support(long totalCases, long openCases, long closedCases, Double medianReplySeconds) {}
    record Snapshot(String state, OffsetDateTime startsAt, OffsetDateTime endsAt, OffsetDateTime observedAt,
                    Trading trading, Support support) {}
}
