package com.projectforecast.web;

import java.time.OffsetDateTime;
import java.util.EnumSet;
import java.util.Set;

import org.springframework.context.ApplicationContext;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import com.projectforecast.TradeCommand.Outcome;
import com.projectforecast.TradeCommand.Side;

/** One synthetic scope per trial. Only observe the current fixture clock, with writers paused. */
final class LiquidityAlertTrial {
    enum Candidate { SHORTAGE, SLIPPAGE, WITHDRAWAL, WAITING }

    private final JdbcClient db;
    private final LiquidityHistory history;
    private final TransactionTemplate transaction;
    private final String market;
    private final Outcome outcome;
    private final Side side;
    private Set<Candidate> active = Set.of();
    private OffsetDateTime last;

    LiquidityAlertTrial(ApplicationContext context, String market, Outcome outcome, Side side) {
        this.market = market;
        this.outcome = outcome;
        this.side = side;
        db = context.getBean(JdbcClient.class);
        history = context.getBean(LiquidityHistory.class);
        transaction = new TransactionTemplate(context.getBean(PlatformTransactionManager.class));
        transaction.setReadOnly(true);
        transaction.setIsolationLevel(TransactionDefinition.ISOLATION_REPEATABLE_READ);
    }

    Set<Candidate> evaluate(OffsetDateTime now) {
        if (last != null && !now.isAfter(last)) return Set.of();
        var current = transaction.execute(status -> observe(now));
        last = now;
        if (current == null) return Set.of(); // Missing evidence cannot rearm an incident.
        var added = current.clone();
        added.removeAll(active);
        active = current;
        return Set.copyOf(added);
    }

    private EnumSet<Candidate> observe(OffsetDateTime now) {
        var view = history.history(market, outcome);
        var rows = view.samples();
        var state = view.health().state();
        var from = now.minusMinutes(5);
        if (state == LiquidityHealth.State.CLOSED || rows.isEmpty()
                || rows.getLast().observedAt().isBefore(from)) return null;

        var result = EnumSet.noneOf(Candidate.class);
        boolean empty = rows.size() >= 3;
        for (int i = 0; empty && i < 3; i++) {
            var row = rows.get(rows.size() - 1 - i);
            empty = !row.closed() && row.bid() == null && row.ask() == null
                    && Math.floorDiv(row.observedAt().toEpochSecond(), 300)
                    == Math.floorDiv(rows.getLast().observedAt().toEpochSecond(), 300) - i;
        }
        if (empty || state == LiquidityHealth.State.LOW || state == LiquidityHealth.State.ONE_SIDED) {
            result.add(Candidate.SHORTAGE);
        } else if (active.contains(Candidate.SHORTAGE)
                && (state == LiquidityHealth.State.INSUFFICIENT || state == LiquidityHealth.State.EMPTY)) {
            // An interrupted streak cannot establish that an existing shortage has cleared.
            result.add(Candidate.SHORTAGE);
        }

        // The first executed price is the best price for an accepted crossing order.
        // Weight by shares before comparing with the threshold, without rounding a display average.
        if (db.sql("""
                with fills as (
                    select f.quantity, f.price,
                        case when c.side = 'BUY' then min(f.price) over (partition by c.sequence)
                             else max(f.price) over (partition by c.sequence) end as best
                    from trade_command c join trade_fill f
                      on f.market_id = c.market_id and f.taker_sequence = c.sequence
                    where c.market_id = :id and c.outcome = :outcome and c.side = :side
                      and c.accepted_at > :from and c.accepted_at <= :now
                )
                select coalesce(sum(quantity) >= 5 and sum(quantity * abs(price - best)) >= 3 * sum(quantity), false)
                from fills
                """).param("id", market).param("outcome", outcome.name()).param("side", side.name())
                .param("from", from).param("now", now).query(Boolean.class).single()) result.add(Candidate.SLIPPAGE);

        if (db.sql("""
                select exists(select 1 from trade_command c join trade_order o
                  on o.market_id = c.market_id and o.sequence = c.order_sequence
                  where c.market_id = :id and c.operation = 'CANCEL' and c.result >= 5
                    and o.outcome = :outcome and o.side <> :side
                    and c.accepted_at > :from and c.accepted_at <= :now)
                """).param("id", market).param("outcome", outcome.name()).param("side", side.name())
                .param("from", from).param("now", now).query(Boolean.class).single()) result.add(Candidate.WITHDRAWAL);

        if (db.sql("""
                select exists(select 1 from trade_order o join trade_command c
                  on c.market_id = o.market_id and c.sequence = o.sequence
                  where o.market_id = :id and o.outcome = :outcome and o.side = :side
                    and o.status = 'OPEN' and o.quantity = o.remaining and c.accepted_at <= :from)
                """).param("id", market).param("outcome", outcome.name()).param("side", side.name())
                .param("from", from).query(Boolean.class).single()) result.add(Candidate.WAITING);
        return result;
    }
}
