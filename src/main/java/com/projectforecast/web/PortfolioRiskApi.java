package com.projectforecast.web;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.util.ArrayList;
import java.util.HashMap;
import java.security.Principal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.sql.ResultSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.server.ResponseStatusException;

@RestController
@Profile("local-web")
@RequestMapping("/api/portfolio/risk")
class PortfolioRiskApi {
    private final JdbcClient db;

    private final Clock clock;
    private final ExchangeReadModel reads;

    private final ExposureMonitor monitor;

    PortfolioRiskApi(JdbcClient db, Clock clock, ExchangeReadModel reads, ExposureMonitor monitor) {
        this.monitor = monitor;
        this.db = db;
        this.clock = clock;
        this.reads = reads;
    }

    record Limits(int marketPercent, int categoryPercent, int totalShares) {}
    record LimitInput(BigDecimal marketPercent, BigDecimal categoryPercent, BigDecimal totalShares) {}
    record Draft(String name, Map<String, String> choices) {}
    record Scenario(UUID id, String name, Map<String, String> choices) {}

    private String actor(Principal user) {
        return db.sql("""
                select t.id from trader t join web_account a on a.trader_id=t.id
                where t.id=:actor and t.eligible and a.role='TRADER'
                """).param("actor", user.getName()).query(String.class).optional()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.FORBIDDEN));
    }

    @GetMapping
    Limits limits(Principal user) {
        return db.sql("select market_percent, category_percent, total_shares from exposure_limits where trader_id=:actor")
                .param("actor", actor(user)).query(Limits.class).optional().orElse(new Limits(0, 0, 0));
    }

    record MarketNet(String marketId, String question, String category, String net) {}
    record RiskDay(LocalDate day, String directional, String largestMarket, String largestCategory,
                   List<MarketNet> markets) {}
    private record Change(LocalDate day, String marketId, String question, String category, BigInteger delta) {}
    record Report(Instant asOf, List<ExchangeReadModel.Position> positions, Limits limits,
                  List<Scenario> scenarios, List<RiskDay> history) {}

    @GetMapping("/history")
    @Transactional(readOnly = true)
    List<RiskDay> history(Principal user) {
        return history(actor(user), clock.instant());
    }

    @GetMapping("/report")
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    Report report(Principal user) {
        String actor = actor(user);
        Instant now = clock.instant();
        return new Report(now, reads.positions(actor), limits(user), scenarios(user), history(actor, now));
    }

    // Each entry changes YES minus NO. Minting and merging change both equally.
    private List<RiskDay> history(String actor, Instant now) {
        LocalDate today = now.atZone(ZoneId.of("Africa/Lagos")).toLocalDate();
        var changes = db.sql("""
                with events as (
                    select o.market_id, c.accepted_at as event_time,
                        case when (o.side='BUY') = (o.outcome='YES') then f.quantity else -f.quantity end as delta
                    from trade_order o join trade_fill f on f.market_id=o.market_id
                        and o.sequence in (f.maker_sequence,f.taker_sequence)
                    join trade_command c on c.market_id=f.market_id and c.sequence=f.taker_sequence
                    where o.trader_id=:actor
                    union all
                    select i.market_id, r.redeemed_at,
                        case when i.outcome='YES' then -i.quantity else i.quantity end
                    from settlement_item i join settlement_redemption r on r.item_id=i.id
                    where i.trader_id=:actor
                ), daily as (
                    select market_id, greatest(cast(:start as date),
                        cast(event_time at time zone 'Africa/Lagos' as date)) as day, sum(delta) as delta
                    from events where event_time <= :now group by 1,2
                )
                select d.day, m.id as market_id, m.question, m.category, d.delta
                from daily d join market m on m.id=d.market_id and not m.pilot_only
                order by d.day, m.id
                """).param("actor", actor).param("start", today.minusDays(29))
                .param("now", now.atOffset(java.time.ZoneOffset.UTC)).query(Change.class).list();
        if (changes.isEmpty()) return List.of();

        // The first day includes all earlier events. Keep only open directional positions.
        var holdings = new LinkedHashMap<String, MarketNet>();
        var days = new ArrayList<RiskDay>();
        int index = 0;
        for (var day = changes.getFirst().day(); !day.isAfter(today); day = day.plusDays(1)) {
            while (index < changes.size() && changes.get(index).day().equals(day)) {
                var change = changes.get(index++);
                var previous = holdings.get(change.marketId());
                var net = previous == null ? change.delta() : new BigInteger(previous.net()).add(change.delta());
                if (net.signum() == 0) holdings.remove(change.marketId());
                else holdings.put(change.marketId(), new MarketNet(change.marketId(), change.question(),
                        change.category(), net.toString()));
            }
            var categories = new HashMap<String, BigInteger>();
            var total = BigInteger.ZERO;
            var largest = BigInteger.ZERO;
            for (var holding : holdings.values()) {
                var amount = new BigInteger(holding.net()).abs();
                total = total.add(amount);
                largest = largest.max(amount);
                categories.merge(holding.category(), amount, BigInteger::add);
            }
            var top = categories.values().stream().reduce(BigInteger.ZERO, BigInteger::max);
            days.add(new RiskDay(day, total.toString(), largest.toString(), top.toString(), List.copyOf(holdings.values())));
        }
        return days;
    }

    private static int limit(BigDecimal n, int max) {
        if (n == null || n.scale() > 0 || n.signum() < 0 || n.compareTo(BigDecimal.valueOf(max)) > 0) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid exposure limit");
        }
        return n.intValueExact();
    }

    @PostMapping
    @Transactional
    Limits saveLimits(Principal user, @RequestBody LimitInput input) {
        String actor = actor(user);
        var limits = new Limits(limit(input.marketPercent(), 100), limit(input.categoryPercent(), 100),
                limit(input.totalShares(), 1_000_000_000));
        db.sql("""
                insert into exposure_limits(trader_id, market_percent, category_percent, total_shares)
                values (:actor, :market, :category, :total)
                on conflict (trader_id) do update set market_percent=excluded.market_percent,
                    category_percent=excluded.category_percent, total_shares=excluded.total_shares
                """).param("actor", actor).param("market", limits.marketPercent())
                .param("category", limits.categoryPercent()).param("total", limits.totalShares()).update();
        monitor.check(new ExposureMonitor.Settings(actor, limits.marketPercent(), limits.categoryPercent(), limits.totalShares()));
        return limits;
    }

    record Breach(UUID id, String scope, String label, int threshold, String amount, String total,
                  Instant detectedAt, Instant acknowledgedAt, Instant endedAt, String reason,
                  String endAmount, String endTotal, Instant recoveryAckAt) {}

    @GetMapping("/breaches")
    List<Breach> breaches(Principal user) {
        return db.sql("""
                select id, scope, label, threshold, amount::text, total::text, detected_at, acknowledged_at,
                       ended_at, reason, end_amount::text, end_total::text, recovery_ack_at
                from (select b.*, row_number() over (partition by ended_at is null order by ended_at desc, id) as n
                      from exposure_breach b where trader_id=:actor) history
                where ended_at is null or n<=50 or (reason='RECOVERED' and recovery_ack_at is null)
                order by ended_at is null desc, coalesce(ended_at,detected_at) desc, id
                """).param("actor", actor(user)).query(Breach.class).list();
    }

    @PostMapping("/breaches/{id}/{event}/acknowledge")
    @Transactional
    @org.springframework.web.bind.annotation.ResponseStatus(HttpStatus.NO_CONTENT)
    void acknowledge(Principal user, @PathVariable UUID id, @PathVariable String event) {
        String actor = actor(user);
        String sql = switch (event) {
            case "breach" -> """
                    update exposure_breach set acknowledged_at=coalesce(acknowledged_at,:now)
                    where trader_id=:actor and id=:id and (ended_at is null or acknowledged_at is not null)
                    """;
            case "recovery" -> """
                    update exposure_breach set recovery_ack_at=coalesce(recovery_ack_at,:now)
                    where trader_id=:actor and id=:id and reason='RECOVERED'
                    """;
            default -> throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        };
        if (db.sql(sql).param("actor", actor).param("id", id)
                .param("now", clock.instant().atOffset(java.time.ZoneOffset.UTC)).update() == 0) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        }
    }

    @GetMapping("/scenarios")
    List<Scenario> scenarios(Principal user) {
        return db.sql("""
                select s.id, s.name, c.market_id, c.outcome
                from portfolio_scenario s join scenario_choice c on c.scenario_id=s.id
                where s.trader_id=:actor order by s.name, c.market_id
                """).param("actor", actor(user)).query((ResultSet rows) -> {
                    var result = new LinkedHashMap<UUID, Scenario>();
                    while (rows.next()) {
                        UUID id = rows.getObject("id", UUID.class);
                        String name = rows.getString("name");
                        var scenario = result.computeIfAbsent(id, key -> new Scenario(key, name, new LinkedHashMap<>()));
                        scenario.choices().put(rows.getString("market_id"), rows.getString("outcome"));
                    }
                    return List.copyOf(result.values());
                });
    }

    @PostMapping("/scenarios")
    @Transactional
    Scenario save(Principal user, @RequestBody Draft draft) {
        String actor = actor(user);
        String name = draft.name() == null ? "" : draft.name().strip();
        var choices = draft.choices();
        if (name.isEmpty() || name.length() > 48 || name.codePoints().anyMatch(Character::isISOControl)
                || choices == null || choices.isEmpty() || choices.values().stream()
                .anyMatch(v -> v == null || !List.of("YES", "NO", "VOID").contains(v))) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Provide a valid name and outcomes");
        }
        // Serialise the per-owner quota check without locking the trading accounts.
        db.sql("insert into exposure_limits(trader_id) values (:actor) on conflict do nothing")
                .param("actor", actor).update();
        db.sql("select trader_id from exposure_limits where trader_id=:actor for update")
                .param("actor", actor).query(String.class).single();
        var names = db.sql("select name from portfolio_scenario where trader_id=:actor")
                .param("actor", actor).query(String.class).list();
        if (names.size() >= 10 || names.stream().anyMatch(name::equalsIgnoreCase)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Use a unique name and keep at most ten scenarios");
        }
        var eligible = db.sql("""
                select distinct p.market_id from position p join market m on m.id=p.market_id
                join resolution_terms terms on terms.market_id=m.id
                where p.trader_id=:actor and (p.available>0 or p.reserved>0)
                    and m.publication_state='OPEN' and not m.pilot_only
                    and not exists(select 1 from resolution_review r where r.market_id=m.id and r.step='FINAL')
                """).param("actor", actor).query(String.class).set();
        if (!eligible.equals(choices.keySet())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Check your current holdings");
        }
        UUID id = UUID.randomUUID();
        db.sql("insert into portfolio_scenario(id,trader_id,name) values (:id,:actor,:name)")
                .param("id", id).param("actor", actor).param("name", name).update();
        choices.forEach((market, outcome) -> db.sql("""
                insert into scenario_choice(scenario_id,market_id,outcome) values (:id,:market,:outcome)
                """).param("id", id).param("market", market).param("outcome", outcome).update());
        return new Scenario(id, name, choices);
    }

    @PostMapping("/scenarios/{id}/delete")
    @Transactional
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void delete(Principal user, @PathVariable UUID id) {
        int removed = db.sql("delete from portfolio_scenario where id=:id and trader_id=:actor")
                .param("id", id).param("actor", actor(user)).update();
        if (removed == 0) throw new ResponseStatusException(HttpStatus.NOT_FOUND);
    }
}
