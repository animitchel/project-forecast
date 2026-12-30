package com.projectforecast.web;

import java.security.Principal;
import java.time.OffsetDateTime;
import java.util.List;

import com.projectforecast.PilotPolicy;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.core.Authentication;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
@Profile("local-web")
@RequestMapping("/api")
class ParticipantApi {
    private final JdbcClient db;
    private final PilotPolicy pilot;
    private final PilotSessionWrites writes;

    ParticipantApi(JdbcClient db, PilotPolicy pilot, PilotSessionWrites writes) {
        this.db = db;
        this.pilot = pilot;
        this.writes = writes;
    }

    record Settings(Boolean showBalances, Boolean showGuide, Boolean tradeUpdates, Boolean resolutionUpdates) {}
    record Watch(Boolean saved) {}
    record Target(String outcome, String direction, java.math.BigDecimal price) {
        boolean valid() {
            return ("YES".equals(outcome) || "NO".equals(outcome))
                    && ("Rise".equals(direction) || "Fall".equals(direction))
                    && price != null && price.signum() > 0 && price.scale() <= 0
                    && price.compareTo(java.math.BigDecimal.valueOf(99)) <= 0;
        }
    }

    record Rule(String listNames, Integer movement, String outcome, String direction, Integer reminder, Boolean muted, Target target) {}
    record Preferences(Settings settings, List<String> watched, java.util.Map<String, Rule> rules) {}
    record Notice(String marketId, String question, OffsetDateTime occurredAt, String message) {}

    private Settings settings(String actor) {
        return db.sql("select show_balances, show_guide, trade_updates, resolution_updates from trader_preferences where trader_id = :actor")
                .param("actor", actor).query(Settings.class).optional().orElse(new Settings(true, true, true, true));
    }

    @GetMapping("/portfolio/preferences")
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public Preferences preferences(Principal user) {
        var rules = db.sql("""
                select m.id, w.list_names, w.movement, w.outcome_filter, w.direction_filter, w.reminder, w.muted,
                    w.target_outcome, w.target_direction, w.target_price
                from watched_market w join market m on m.id = w.market_id
                where w.trader_id = :actor and w.saved and m.publication_state = 'OPEN' and m.pilot_only = :pilot
                order by m.id
                """).param("actor", user.getName()).param("pilot", pilot.isMember(user.getName())).query(rs -> {
                    var result = new java.util.LinkedHashMap<String, Rule>();
                    while (rs.next()) {
                        result.put(rs.getString(1), new Rule(rs.getString(2), rs.getInt(3), rs.getString(4),
                                rs.getString(5), rs.getInt(6), rs.getBoolean(7), rs.getString(8) == null ? null :
                                        new Target(rs.getString(8), rs.getString(9), rs.getBigDecimal(10))));
                    }
                    return result;
                });
        return new Preferences(settings(user.getName()), List.copyOf(rules.keySet()), rules);
    }

    @PostMapping("/portfolio/preferences")
    public Settings save(Authentication user, @RequestBody Settings value) {
        if (value.showBalances() == null || value.showGuide() == null || value.tradeUpdates() == null
                || value.resolutionUpdates() == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "All four preferences are required");
        }
        return writes.execute(user, () -> {
            db.sql("""
                    insert into trader_preferences(trader_id, show_balances, show_guide, trade_updates, resolution_updates)
                    values (:actor, :balances, :guide, :trades, :results)
                    on conflict (trader_id) do update set show_balances = excluded.show_balances,
                        show_guide = excluded.show_guide, trade_updates = excluded.trade_updates,
                        resolution_updates = excluded.resolution_updates
                    """).param("actor", user.getName()).param("balances", value.showBalances())
                    .param("guide", value.showGuide()).param("trades", value.tradeUpdates())
                    .param("results", value.resolutionUpdates()).update();
            return value;
        });
    }

    @PostMapping("/markets/{id}/watch")
    @Transactional
    public Watch watch(Authentication user, @PathVariable String id, @RequestBody Watch value) {
        if (value.saved() == null) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Choose a saved state");
        return writes.execute(user, () -> {
            int changed = db.sql("""
                    insert into watched_market(trader_id, market_id, saved)
                    select :actor, m.id, :saved from market m
                    where m.id = :market and m.publication_state = 'OPEN' and m.pilot_only = :pilot
                    on conflict (trader_id, market_id) do update set saved = excluded.saved,
                        list_names = case when excluded.saved then watched_market.list_names else '' end,
                        movement = case when excluded.saved then watched_market.movement else -1 end,
                        outcome_filter = case when excluded.saved then watched_market.outcome_filter else 'Both' end,
                        direction_filter = case when excluded.saved then watched_market.direction_filter else 'Either' end,
                        reminder = case when excluded.saved then watched_market.reminder else -1 end,
                        muted = excluded.saved and watched_market.muted,
                        target_outcome = case when excluded.saved then watched_market.target_outcome end,
                        target_direction = case when excluded.saved then watched_market.target_direction end,
                        target_price = case when excluded.saved then watched_market.target_price end,
                        target_ready = excluded.saved and watched_market.target_ready,
                        recorded_at = case when excluded.saved then watched_market.recorded_at end,
                        sampled_at = case when excluded.saved then watched_market.sampled_at end,
                        previous_yes = case when excluded.saved then watched_market.previous_yes end,
                        previous_no = case when excluded.saved then watched_market.previous_no end,
                        previous_volume = case when excluded.saved then watched_market.previous_volume end,
                        previous_open = case when excluded.saved then watched_market.previous_open end,
                        snoozed_until = case when excluded.saved then watched_market.snoozed_until end,
                        reminded_for = case when excluded.saved then watched_market.reminded_for end
                    """).param("actor", user.getName()).param("market", id).param("saved", value.saved())
                    .param("pilot", pilot.isMember(user.getName())).update();
            if (!value.saved()) {
                db.sql("delete from watch_observation where trader_id=:actor and market_id=:id")
                        .param("actor", user.getName()).param("id", id).update();
                db.sql("delete from market_notification where trader_id=:actor and market_id=:id")
                        .param("actor", user.getName()).param("id", id).update();
            }
            if (changed != 1) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Market unavailable");
            return value;
        });
    }

    @PostMapping("/markets/{id}/alerts")
    @Transactional
    public Rule configure(Principal user, @PathVariable String id, @RequestBody Rule rule) {
        var target = rule.target();
        if ((target != null && !target.valid()) || rule.listNames() == null || rule.listNames().length() > 198
                || rule.movement() == null || rule.movement() < -1 || rule.movement() > 99
                || rule.outcome() == null || !List.of("Both", "YES", "NO").contains(rule.outcome())
                || rule.direction() == null || !List.of("Either", "Rise", "Fall").contains(rule.direction())
                || rule.reminder() == null || !List.of(-1, 0, 15, 60, 1440).contains(rule.reminder())
                || rule.muted() == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid market alert settings");
        }
        if (!rule.listNames().isEmpty()) {
            var names = rule.listNames().split(",", -1);
            var unique = new java.util.HashSet<String>();
            for (String name : names) {
                if (names.length > 6 || !name.matches("[\\p{L}0-9][\\p{L}0-9 _-]{0,31}") || !name.equals(name.strip())
                        || !unique.add(name)) {
                    throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid watchlist names");
                }
            }
        }
        int updated = db.sql("""
                update watched_market w set list_names = :names, movement = :movement, outcome_filter = :outcome,
                    direction_filter = :direction, reminder = :reminder, muted = :muted,
                    target_ready = target_ready and (target_outcome, target_direction, target_price)
                        is not distinct from (:side, :crossing, :price),
                    target_outcome = :side, target_direction = :crossing, target_price = :price
                from market m where w.trader_id = :actor and w.saved and w.market_id = :market
                    and m.id = w.market_id and m.publication_state = 'OPEN' and not m.pilot_only
                """).param("actor", user.getName()).param("market", id).param("names", rule.listNames())
                .param("movement", rule.movement()).param("outcome", rule.outcome()).param("direction", rule.direction())
                .param("side", target == null ? null : target.outcome())
                .param("crossing", target == null ? null : target.direction())
                .param("price", target == null ? null : target.price().intValueExact())
                .param("reminder", rule.reminder()).param("muted", rule.muted()).update();
        if (updated != 1) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Saved market unavailable");
        if (rule.muted()) {
            db.sql("""
                    update market_notification set email_left=0,push_left=0,
                        email_state=case when email_left>0 or email_state='Sending' then 'Cancelled' else email_state end,
                        push_state=case when push_left>0 or push_state='Sending' then 'Cancelled' else push_state end,
                        email_changed=case when email_left>0 or email_state='Sending' then now() else email_changed end,
                        push_changed=case when push_left>0 or push_state='Sending' then now() else push_changed end
                    where trader_id=:actor and market_id=:id
                    """)
                    .param("actor", user.getName()).param("id", id).update();
        }
        return rule;
    }

    @GetMapping("/portfolio/updates")
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public List<Notice> updates(Principal user) {
        var flags = settings(user.getName());
        return db.sql("""
                with interested as (
                    select market_id from watched_market where trader_id = :actor and saved
                    union select market_id from trade_command where actor = :actor
                    union select market_id from resolution_challenge where trader_id = :actor
                ), events(market_id, occurred_at, message) as (
                    select f.market_id, c.accepted_at, 'Fill · ' || o.side || ' ' || f.quantity || ' ' || o.outcome
                        || ' at ' || f.price || ' credits each'
                    from trade_fill f join trade_order o on o.market_id = f.market_id
                        and o.sequence in (f.maker_sequence, f.taker_sequence)
                    join trade_command c on c.market_id = f.market_id and c.sequence = f.taker_sequence
                    where :trades and o.trader_id = :actor
                    union all
                    select market_id, accepted_at, 'Cancelled · Order #' || order_sequence || ' · ' || result || ' unfilled'
                    from trade_command where :trades and actor = :actor and operation = 'CANCEL' and result > 0
                    union all
                    select o.market_id, c.accepted_at, 'Cutoff · Order #' || o.sequence || ' remainder cancelled'
                    from trade_order o join trade_command c on c.market_id = o.market_id and c.operation = 'CLOSE'
                    where :trades and o.trader_id = :actor and o.status = 'CANCELLED'
                      and not exists (select 1 from trade_command x where x.market_id = o.market_id
                        and x.operation = 'CANCEL' and x.order_sequence = o.sequence and x.result > 0)
                    union all
                    select r.market_id, r.reviewed_at,
                        case r.step when 'PUBLISHED' then 'Proposed' else 'Final' end || ' · ' || p.outcome || ' · v' || p.version
                    from resolution_review r join resolution_proposal p using (market_id, version)
                    join interested i using (market_id) where :results
                    union all
                    select c.market_id, d.decided_at, case when d.upheld then 'Challenge upheld' else 'Challenge rejected' end
                        || ' · v' || c.version
                    from resolution_challenge c join challenge_decision d on d.challenge_id = c.id
                    where :results and c.trader_id = :actor
                    union all
                    select i.market_id, r.redeemed_at, 'Settlement · ' || i.outcome || ' · ' || i.payout || ' credits received'
                    from settlement_item i join settlement_redemption r on r.item_id = i.id
                    where :results and i.trader_id = :actor
                )
                select e.market_id, m.question, e.occurred_at, e.message from events e join market m on m.id = e.market_id
                where m.publication_state = 'OPEN' and m.pilot_only = :pilot
                order by e.occurred_at desc, e.market_id, e.message limit 25
                """).param("actor", user.getName()).param("pilot", pilot.isMember(user.getName()))
                .param("trades", flags.tradeUpdates()).param("results", flags.resolutionUpdates()).query(Notice.class).list();
    }
}
