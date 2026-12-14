package com.projectforecast.web;

import java.math.BigDecimal;
import java.security.Principal;
import java.time.Clock;
import java.time.OffsetDateTime;
import java.util.HashSet;
import java.util.List;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import com.projectforecast.TradeCommand.Outcome;

@RestController
@Profile("local-web")
@RequestMapping("/api/staff/liquidity-alerts")
class LiquidityAlerts {
    record Rules(int shares, int credits, int minutes) {
        Rules {
            if (shares < 1 || credits < 1 || credits > 98 || minutes < 1 || minutes > 1440)
                throw new IllegalArgumentException("Invalid liquidity rehearsal thresholds");
        }
    }
    record Evidence(String marketId, String outcome, String side, String kind, BigDecimal units, BigDecimal cost) {
        boolean triggers(Rules rules) {
            return switch (kind) {
                case "WAITING" -> units.compareTo(BigDecimal.valueOf(60L * rules.minutes())) >= 0;
                case "WITHDRAWAL" -> units.compareTo(BigDecimal.valueOf(rules.shares())) >= 0;
                case "SLIPPAGE" -> units.compareTo(BigDecimal.valueOf(rules.shares())) >= 0
                        && cost.compareTo(units.multiply(BigDecimal.valueOf(rules.credits()))) >= 0;
                default -> throw new IllegalArgumentException("Unknown liquidity evidence");
            };
        }

        Signal signal() { return new Signal(marketId, outcome, side, kind); }
    }

    record Signal(String marketId, String outcome, String side, String kind) {}
    record Scope(String marketId, String outcome, boolean closed, OffsetDateTime firstOrder) {}
    record Entry(long id, String question, String outcome, String side, String kind, String priority,
                 OffsetDateTime openedAt, OffsetDateTime acknowledgedAt, OffsetDateTime resolvedAt,
                 OffsetDateTime clearedAt, String reason) {}
    record Board(boolean enabled, Rules rules, OffsetDateTime checkedAt, boolean stale, List<Entry> entries) {}

    private final JdbcClient db;
    private final LiquidityHistory history;
    private final Clock clock;
    private final boolean enabled;
    private final Rules rules;

    LiquidityAlerts(JdbcClient db, LiquidityHistory history, Clock clock,
                    @Value("${forecast.liquidity-alerts.enabled:false}") boolean enabled,
                    @Value("${forecast.liquidity-sampling:true}") boolean sampling,
                    @Value("${forecast.liquidity-alerts.shares:5}") int shares,
                    @Value("${forecast.liquidity-alerts.credits:3}") int credits,
                    @Value("${forecast.liquidity-alerts.minutes:5}") int minutes) {
        this.db = db;
        this.history = history;
        this.clock = clock;
        this.enabled = enabled && sampling;
        this.rules = new Rules(shares, credits, minutes);
    }

    boolean enabled() { return enabled; }

    @Transactional(isolation = Isolation.REPEATABLE_READ, timeout = 10)
    public void scan() {
        var now = OffsetDateTime.now(clock);
        if (db.sql("update liquidity_scan set checked_at = :now where checked_at is null or checked_at < :now")
                .param("now", now).update() == 0) return;
        var scopes = db.sql("""
                select m.id as market_id, o.outcome, (m.closed or m.closes_at <= :now) as closed,
                       min(c.accepted_at) as first_order
                from market m join trade_order o on o.market_id = m.id
                join trade_command c on c.market_id = o.market_id and c.sequence = o.sequence
                where m.publication_state = 'OPEN' and not m.pilot_only
                group by m.id, o.outcome
                """).param("now", now).query(Scope.class).list();
        var events = events(now);
        var active = new HashSet<>(db.sql("""
                select market_id, outcome, side, kind from liquidity_alert where cleared_at is null
                """).query(Signal.class).list());
        for (var scope : scopes) {
            var book = new Signal(scope.marketId(), scope.outcome(), "BOOK", "SHORTAGE");
            var present = new HashSet<Signal>();
            if (!scope.closed()) {
                var view = history.history(scope.marketId(), Outcome.valueOf(scope.outcome()));
                var rows = view.samples();
                if (rows.isEmpty() || rows.getLast().observedAt().isBefore(now.minusMinutes(5))) continue;
                if (shortage(view, scope.firstOrder(), active.contains(book))) present.add(book);
                events.stream().filter(e -> matches(scope, e)).forEach(present::add);
            }
            for (var signal : present) {
                if (!active.contains(signal)) db.sql("""
                        insert into liquidity_alert(market_id, outcome, side, kind, opened_at)
                        values (?, ?, ?, ?, ?)
                        """).params(signal.marketId(), signal.outcome(), signal.side(), signal.kind(), now).update();
            }
            for (var signal : active) {
                if (matches(scope, signal) && !present.contains(signal)) db.sql("""
                        update liquidity_alert set cleared_at = ?, reason = ?
                        where market_id = ? and outcome = ? and side = ? and kind = ? and cleared_at is null
                        """).params(now, scope.closed() ? "CLOSED" : "RECOVERED", signal.marketId(),
                                signal.outcome(), signal.side(), signal.kind()).update();
            }
        }
    }

    static boolean shortage(LiquidityHistory.History view, OffsetDateTime firstOrder, boolean ongoing) {
        var rows = view.samples();
        var state = view.health().state();
        boolean empty = rows.size() >= 3;
        for (int i = 0; empty && i < 3; i++) {
            var row = rows.get(rows.size() - 1 - i);
            empty = !row.closed() && row.bid() == null && row.ask() == null
                    && !row.observedAt().isBefore(firstOrder)
                    && row.observedAt().toEpochSecond() / 300 == rows.getLast().observedAt().toEpochSecond() / 300 - i;
        }
        return empty || state == LiquidityHealth.State.LOW || state == LiquidityHealth.State.ONE_SIDED
                || (ongoing && (state == LiquidityHealth.State.INSUFFICIENT
                || state == LiquidityHealth.State.EMPTY));
    }

    private static boolean matches(Scope scope, Signal signal) {
        return signal.marketId().equals(scope.marketId()) && signal.outcome().equals(scope.outcome());
    }

    private List<Signal> events(OffsetDateTime now) {
        return db.sql("""
                with recent as (
                    select c.* from trade_command c join market m on m.id = c.market_id
                    where m.publication_state = 'OPEN' and not m.pilot_only
                      and c.accepted_at > :start and c.accepted_at <= :now
                ), fills as (
                    select c.market_id, c.outcome, c.side, f.quantity, f.price,
                        case when c.side = 'BUY' then min(f.price) over w else max(f.price) over w end as best
                    from recent c join trade_fill f on f.market_id = c.market_id and f.taker_sequence = c.sequence
                    window w as (partition by c.market_id, c.sequence)
                )
                select market_id, outcome, side, 'SLIPPAGE' as kind, sum(quantity) as units,
                       sum(quantity * abs(price - best)) as cost from fills
                group by market_id, outcome, side
                union all
                select o.market_id, o.outcome, case when o.side = 'BUY' then 'SELL' else 'BUY' end,
                       'WITHDRAWAL', max(c.result), 0
                from recent c join trade_order o on o.market_id = c.market_id and o.sequence = c.order_sequence
                where c.operation = 'CANCEL' group by o.market_id, o.outcome, o.side
                union all
                select o.market_id, o.outcome, o.side, 'WAITING',
                       extract(epoch from (cast(:now as timestamptz) - min(c.accepted_at))), 0
                from trade_order o join trade_command c on c.market_id = o.market_id and c.sequence = o.sequence
                join market m on m.id = o.market_id
                where m.publication_state = 'OPEN' and not m.pilot_only
                  and o.status = 'OPEN' and o.quantity = o.remaining group by o.market_id, o.outcome, o.side
                """).param("start", now.minusMinutes(5)).param("now", now)
                .query(Evidence.class).list().stream().filter(e -> e.triggers(rules)).map(Evidence::signal).toList();
    }

    @GetMapping
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public Board board() {
        var checked = db.sql("select checked_at from liquidity_scan where checked_at is not null")
                .query(OffsetDateTime.class).optional().orElse(null);
        var entries = db.sql("""
                with visible as (
                    select a.id, m.question, a.outcome, a.side, a.kind,
                           case when kind in ('SHORTAGE','SLIPPAGE') then 'High'
                                when kind = 'WITHDRAWAL' then 'Medium' else 'Low' end as priority,
                           opened_at, acknowledged_at, resolved_at, cleared_at, reason,
                           coalesce(resolved_at, cleared_at) as finished
                    from liquidity_alert a join market m on m.id = a.market_id
                    where m.publication_state = 'OPEN' and not m.pilot_only
                )
                select * from visible where finished is null or id in
                    (select id from visible where finished is not null order by finished desc, id desc limit 50)
                order by finished desc nulls first, case priority when 'High' then 1 when 'Medium' then 2 else 3 end, id
                """).query(Entry.class).list();
        return new Board(enabled, rules, checked, checked == null || checked.isBefore(OffsetDateTime.now(clock).minusMinutes(6)), entries);
    }

    @PostMapping("/{id}/{action:acknowledge|resolve}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void review(@PathVariable long id, @PathVariable String action, Principal actor) {
        boolean resolve = action.equals("resolve");
        String change = resolve
                ? "resolved_at = coalesce(resolved_at, :now), resolved_by = coalesce(resolved_by, :actor)"
                : "acknowledged_at = coalesce(acknowledged_at, :now), acknowledged_by = coalesce(acknowledged_by, :actor)";
        int updated = db.sql("update liquidity_alert a set " + change + """
                 from market m where a.id = :id and a.market_id = m.id and m.publication_state = 'OPEN'
                 and not m.pilot_only and a.cleared_at is null and (not :resolve or a.acknowledged_at is not null)
                """).param("id", id).param("now", OffsetDateTime.now(clock)).param("actor", actor.getName())
                .param("resolve", resolve).update();
        if (updated == 0) throw new ResponseStatusException(HttpStatus.CONFLICT, "Refresh the alert list before reviewing.");
    }
}
