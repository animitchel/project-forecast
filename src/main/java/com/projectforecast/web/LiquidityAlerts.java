package com.projectforecast.web;

import java.math.BigDecimal;
import java.security.Principal;
import java.time.Clock;
import java.time.OffsetDateTime;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Profile;
import org.springframework.dao.ConcurrencyFailureException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;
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
    record Evidence(String marketId, String outcome, String side, String kind, BigDecimal units, BigDecimal cost,
                    BigDecimal priorDepth, BigDecimal depth, Integer gap) {
        boolean triggers(Rules rules) {
            var size = BigDecimal.valueOf(rules.shares());
            return switch (kind) {
                case "WAITING" -> units.compareTo(BigDecimal.valueOf(60L * rules.minutes())) >= 0
                        && (gap == null || gap <= 4);
                case "WITHDRAWAL" -> units.compareTo(size) >= 0
                        && (depth.signum() == 0 || (priorDepth.subtract(depth).compareTo(size) >= 0
                            && depth.add(depth).compareTo(priorDepth) <= 0));
                case "SLIPPAGE" -> cost.compareTo(size.multiply(BigDecimal.valueOf(rules.credits()))) >= 0
                        && cost.compareTo(units.multiply(BigDecimal.valueOf(rules.credits()))) >= 0;
                default -> throw new IllegalArgumentException("Unknown liquidity evidence");
            };
        }

        String explanation() {
            return switch (kind) {
                case "WAITING" -> "Untouched best order waited " + units.longValue() + " seconds. "
                        + (gap == null ? "No opposing quote." : "Spread of " + gap + " credits.");
                case "WITHDRAWAL" -> units + " shares cancelled in five minutes. Opposing depth fell from "
                        + priorDepth + " to " + depth + " shares across all prices.";
                case "SLIPPAGE" -> units + " shares executed in five minutes with " + cost
                        + " adverse credits against each incoming order’s best fill.";
                default -> throw new IllegalArgumentException("Unknown liquidity evidence");
            };
        }

        Signal signal() { return new Signal(marketId, outcome, side, kind); }
    }

    record Signal(String marketId, String outcome, String side, String kind) {}
    record Scope(String marketId, String outcome, boolean closed, OffsetDateTime firstOrder) {}
    record Entry(long id, String question, String outcome, String side, String kind, String priority,
                 OffsetDateTime openedAt, OffsetDateTime acknowledgedAt, OffsetDateTime resolvedAt,
                 OffsetDateTime clearedAt, String reason, String evidence) {}
    record Board(boolean enabled, Rules rules, OffsetDateTime checkedAt, boolean stale, List<Entry> entries) {}

    private final JdbcClient db;
    private final LiquidityHistory history;
    private final Clock clock;
    private final boolean enabled;
    private final Rules rules;
    private final TransactionTemplate scanTransaction;

    LiquidityAlerts(JdbcClient db, LiquidityHistory history, Clock clock, PlatformTransactionManager manager,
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
        scanTransaction = new TransactionTemplate(manager);
        scanTransaction.setIsolationLevel(TransactionDefinition.ISOLATION_REPEATABLE_READ);
        scanTransaction.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        scanTransaction.setTimeout(10);
    }

    boolean enabled() { return enabled; }

    public void scan() {
        // The episode foreign key can race a market sequence update. Retry the whole
        // snapshot, including the scan watermark, only after the failed attempt rolls back.
        for (int attempt = 1; ; attempt++) {
            try {
                scanTransaction.executeWithoutResult(status -> scanOnce());
                return;
            } catch (ConcurrencyFailureException conflict) {
                if (attempt == 3) throw conflict;
            }
        }
    }

    private void scanOnce() {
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
            var present = new HashMap<Signal, String>();
            if (!scope.closed()) {
                var view = history.history(scope.marketId(), Outcome.valueOf(scope.outcome()));
                var rows = view.samples();
                if (rows.isEmpty() || rows.getLast().observedAt().isBefore(now.minusMinutes(5))) continue;
                String shortage = shortageReason(view, scope.firstOrder(), active.contains(book));
                if (shortage != null) present.put(book, shortage);
                events.stream().filter(e -> matches(scope, e.signal()))
                        .forEach(e -> present.put(e.signal(), e.explanation()));
            }
            for (var signal : present.keySet()) {
                if (!active.contains(signal)) db.sql("""
                        insert into liquidity_alert(market_id, outcome, side, kind, opened_at, evidence)
                        values (?, ?, ?, ?, ?, ?)
                        """).params(signal.marketId(), signal.outcome(), signal.side(), signal.kind(), now,
                                present.get(signal)).update();
            }
            for (var signal : active) {
                if (matches(scope, signal) && !present.containsKey(signal)) db.sql("""
                        update liquidity_alert set cleared_at = ?, reason = ?
                        where market_id = ? and outcome = ? and side = ? and kind = ? and cleared_at is null
                        """).params(now, scope.closed() ? "CLOSED" : "RECOVERED", signal.marketId(),
                                signal.outcome(), signal.side(), signal.kind()).update();
            }
        }
    }

    static String shortageReason(LiquidityHistory.History view, OffsetDateTime firstOrder, boolean ongoing) {
        var rows = view.samples();
        String unknown = ongoing ? "Awaiting consecutive observations." : null;
        if (rows.size() < 3) return unknown;
        boolean missingBids = true, missingAsks = true;
        for (int i = 0; i < 3; i++) {
            var row = rows.get(rows.size() - 1 - i);
            if (row.closed() || row.observedAt().isBefore(firstOrder)
                    || row.observedAt().toEpochSecond() / 300 != rows.getLast().observedAt().toEpochSecond() / 300 - i)
                return unknown;
            missingBids &= row.bid() == null;
            missingAsks &= row.ask() == null;
        }
        if (missingBids && missingAsks) return "Three consecutive empty observations.";
        if (missingBids) return "No bids in three consecutive observations.";
        if (missingAsks) return "No asks in three consecutive observations.";
        return switch (view.health().state()) {
            case LOW -> view.health().reason();
            case INSUFFICIENT, EMPTY -> unknown;
            default -> null;
        };
    }

    private static boolean matches(Scope scope, Signal signal) {
        return signal.marketId().equals(scope.marketId()) && signal.outcome().equals(scope.outcome());
    }

    private List<Evidence> events(OffsetDateTime now) {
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
                ), pulls as (
                    select o.market_id, o.outcome, o.side, o.sequence as placed, c.sequence, c.result
                    from recent c join trade_order o on o.market_id = c.market_id and o.sequence = c.order_sequence
                    where c.operation = 'CANCEL' and c.result > 0
                ), withdrawals as (
                    select market_id, outcome, side, min(sequence) as first_pull, sum(result) as cancelled
                    from pulls group by market_id, outcome, side
                ), resting as (
                    select o.*, c.accepted_at,
                        max(o.price) filter (where o.side = 'BUY') over book as bid,
                        min(o.price) filter (where o.side = 'SELL') over book as ask
                    from trade_order o join trade_command c using (market_id, sequence)
                    join market m on m.id = o.market_id
                    where m.publication_state = 'OPEN' and not m.pilot_only and o.status = 'OPEN'
                    window book as (partition by o.market_id, o.outcome)
                )
                select market_id, outcome, side, 'SLIPPAGE' as kind, sum(quantity) as units,
                       sum(quantity * abs(price - best)) as cost, null::numeric as prior_depth,
                       null::numeric as depth, null::integer as gap from fills
                group by market_id, outcome, side
                union all
                -- Restore only shares resting before the first cancellation. Later placements
                -- contribute to current depth but cannot inflate the original book.
                select w.market_id, w.outcome, case when w.side = 'BUY' then 'SELL' else 'BUY' end,
                       'WITHDRAWAL', w.cancelled, 0,
                       coalesce(sum(r.remaining) filter (where r.sequence < w.first_pull), 0)
                       + (select sum(p.result) from pulls p where p.market_id = w.market_id
                          and p.outcome = w.outcome and p.side = w.side and p.placed < w.first_pull)
                       + coalesce((select sum(f.quantity) from recent c
                          join trade_fill f on f.market_id = c.market_id and f.taker_sequence = c.sequence
                          where c.market_id = w.market_id and c.outcome = w.outcome and c.side <> w.side
                            and c.sequence > w.first_pull and f.maker_sequence < w.first_pull), 0),
                       coalesce(sum(r.remaining), 0), null
                from withdrawals w left join resting r using (market_id, outcome, side)
                group by w.market_id, w.outcome, w.side, w.cancelled, w.first_pull
                union all
                select market_id, outcome, side, 'WAITING',
                       extract(epoch from (cast(:now as timestamptz) - min(accepted_at))), 0, null, null, ask - bid
                from resting where quantity = remaining and price = case when side = 'BUY' then bid else ask end
                group by market_id, outcome, side, ask, bid
                """).param("start", now.minusMinutes(5)).param("now", now)
                .query(Evidence.class).list().stream().filter(e -> e.triggers(rules)).toList();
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
                           opened_at, acknowledged_at, resolved_at, cleared_at, reason, evidence,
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
