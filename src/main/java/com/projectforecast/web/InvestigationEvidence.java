package com.projectforecast.web;

import java.time.OffsetDateTime;
import java.util.List;
import org.springframework.jdbc.core.simple.JdbcClient;

final class InvestigationEvidence {
    record Event(OffsetDateTime occurredAt, String description, boolean observed) {}
    record Window(List<Event> commands, List<Event> samples, boolean truncated) {}

    static Window read(JdbcClient db, LiquidityInvestigations.Case item, OffsetDateTime now) {
        return read(db, item.marketId(), item.outcome(), item.openedAt(), now);
    }

    static Window read(JdbcClient db, String market, String outcome, OffsetDateTime opening, OffsetDateTime now) {
        var from = opening.minusMinutes(15);
        var until = opening.plusMinutes(15);
        if (until.isAfter(now)) until = now;
        // Limit the commands before aggregating fills. Keep trader identities and command keys out of the response.
        var events = db.sql("""
                with nearby as (
                    select c.market_id, c.sequence, c.accepted_at, c.operation, o.side, o.price,
                           case when c.operation = 'CANCEL' then c.result else o.quantity end as shares
                    from trade_command c join trade_order o on o.market_id = c.market_id and
                         o.sequence = case when c.operation = 'CANCEL' then c.order_sequence else c.sequence end
                    where c.market_id = :market and o.outcome = :outcome and c.operation in ('ORDER','CANCEL')
                      and c.accepted_at between :start and :end
                    order by abs(extract(epoch from (c.accepted_at - cast(:opening as timestamptz)))), c.sequence
                    limit 101
                )
                select n.accepted_at as occurred_at, true as observed,
                       concat(n.operation, ' ', n.side, ' · ', n.shares, ' shares at ', n.price,
                         case when sum(f.quantity) > 0 then concat(' · ', sum(f.quantity),
                              ' filled at ', min(f.price), '–', max(f.price), ' credits · ',
                              sum(f.quantity * f.price), ' credits total') else '' end) as description
                from nearby n left join trade_fill f on f.market_id = n.market_id and f.taker_sequence = n.sequence
                group by n.sequence, n.accepted_at, n.operation, n.side, n.shares, n.price
                order by abs(extract(epoch from (n.accepted_at - cast(:opening as timestamptz)))), n.sequence
                """).param("market", market).param("outcome", outcome).param("start", from)
                .param("end", until).param("opening", opening).query(Event.class).list();
        var samples = db.sql("""
                select coalesce(s.observed_at, bucket) as occurred_at, s.observed_at is not null as observed,
                       case when s.observed_at is null then 'Sample unavailable for this bucket'
                            when s.closed then 'Sample · closed'
                            else concat('Sample · ', s.bid_shares, ' bids, best ', coalesce(s.bid::text, '—'),
                                        ' · ', s.ask_shares, ' asks, best ', coalesce(s.ask::text, '—')) end as description
                from generate_series(date_bin(interval '5 minutes', cast(:start as timestamptz), timestamptz 'epoch'),
                                     cast(:end as timestamptz), interval '5 minutes') bucket
                left join liquidity_sample s on s.market_id = :market and s.outcome = :outcome
                    and s.observed_at >= bucket and s.observed_at < bucket + interval '5 minutes'
                    and s.observed_at <= :end
                order by bucket
                """).param("market", market).param("outcome", outcome).param("start", from)
                .param("end", until).query(Event.class).list();
        return new Window(events.stream().limit(100).sorted(java.util.Comparator.comparing(Event::occurredAt)).toList(),
                samples, events.size() > 100);
    }
}
