package com.projectforecast.web;

import java.math.BigDecimal;
import java.util.Objects;
import java.security.Principal;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.UUID;

import com.projectforecast.web.PortfolioRiskApi.LimitInput;
import com.projectforecast.web.PortfolioRiskApi.Limits;
import com.projectforecast.web.PortfolioRiskApi.RuleInput;
import com.projectforecast.web.PortfolioRiskApi.RuleKey;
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
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
@Profile("local-web")
@RequestMapping("/api/portfolio/risk")
class RiskProfiles {
    private final JdbcClient db;
    private final PortfolioRiskApi risk;

    private final Clock clock;

    private final RiskVersions versions;

    RiskProfiles(JdbcClient db, PortfolioRiskApi risk, Clock clock, RiskVersions versions) {
        this.versions = versions;
        this.clock = clock;
        this.db = db;
        this.risk = risk;
    }

    record Saved(UUID id, String name, Limits limits) {}
    record Snapshot(String name, Limits expected) {}
    record Batch(Limits expected, LimitInput defaults, List<RuleInput> rules) {}

    record Comparison(Instant asOf, Limits current, List<Saved> saved, List<PortfolioRiskApi.RiskDay> history) {}

    @GetMapping("/profiles/comparison")
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    Comparison comparison(Principal user) {
        String actor = risk.actor(user);
        Instant now = clock.instant();
        return new Comparison(now, risk.limits(user), profiles(user), risk.history(actor, now));
    }

    @GetMapping("/profiles")
    List<Saved> profiles(Principal user) {
        return db.sql("""
                select p.id, p.name, p.market_percent, p.category_percent, p.total_shares,
                       r.scope, r.subject, coalesce(m.question, nullif(r.subject,''), r.scope) as label,
                       r.percent_limit, r.notify_breach, r.notify_recovery
                from risk_profile p left join risk_profile_rule r on p.id=r.profile_id
                left join market m on r.scope='MARKET' and m.id=r.subject
                    and m.publication_state='OPEN' and not m.pilot_only
                where p.trader_id=:actor order by p.name, r.scope, r.subject
                """).param("actor", risk.actor(user)).query((java.sql.ResultSet rows) -> {
                    var saved = new LinkedHashMap<UUID, Saved>();
                    while (rows.next()) {
                        var id = rows.getObject("id", UUID.class);
                        if (!saved.containsKey(id)) {
                            var limits = new Limits(rows.getInt("market_percent"), rows.getInt("category_percent"),
                                    rows.getInt("total_shares"), new ArrayList<>());
                            saved.put(id, new Saved(id, rows.getString("name"), limits));
                        }
                        if (rows.getString("scope") != null) saved.get(id).limits().rules().add(
                                new ExposureMonitor.Rule(rows.getString("scope"), rows.getString("subject"),
                                        rows.getString("label"), rows.getObject("percent_limit", Integer.class),
                                        rows.getBoolean("notify_breach"), rows.getBoolean("notify_recovery")));
                    }
                    return List.copyOf(saved.values());
                });
    }

    private String lockCurrent(Principal user, Limits expected) {
        var actor = risk.actor(user);
        risk.lockSettings(actor);
        if (!risk.limits(user).equals(expected)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Settings changed. Review the latest limits.");
        }
        return actor;
    }

    @PostMapping("/profiles")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Transactional
    void save(Principal user, @RequestBody Snapshot input) {
        var name = input.name() == null ? "" : input.name().strip();
        if (name.isEmpty() || name.length() > 48 || name.codePoints().anyMatch(Character::isISOControl)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        }
        var actor = lockCurrent(user, input.expected());
        checkName(actor, name);
        var id = UUID.randomUUID();
        var current = risk.limits(user);
        store(actor, id, name, current);
        versions.append(actor, "CREATE", id, name, null, current, null);
    }

    private void checkName(String actor, String name) {
        if (db.sql("""
                select count(*)>=10 or coalesce(bool_or(lower(name)=lower(:name)),false)
                from risk_profile where trader_id=:actor
                """).param("actor", actor).param("name", name).query(Boolean.class).single()) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Use a unique name and keep at most ten profiles.");
        }
    }

    private void store(String actor, UUID id, String name, Limits limits) {
        db.sql("""
                insert into risk_profile(id,trader_id,name,market_percent,category_percent,total_shares)
                values (:id,:actor,:name,:market,:category,:total)
                """).param("id", id).param("actor", actor).param("name", name)
                .param("market", limits.marketPercent()).param("category", limits.categoryPercent())
                .param("total", limits.totalShares()).update();
        for (var rule : limits.rules()) {
            db.sql("""
                    insert into risk_profile_rule(profile_id,scope,subject,percent_limit,notify_breach,notify_recovery)
                    values (:id,:scope,:subject,:percent,:breach,:recovery)
                    """).param("id", id).param("scope", rule.scope()).param("subject", rule.subject())
                    .param("percent", rule.percentLimit(), java.sql.Types.INTEGER).param("breach", rule.notifyBreach())
                    .param("recovery", rule.notifyRecovery()).update();
        }
    }

    private Saved find(Principal user, UUID id) {
        return profiles(user).stream().filter(p -> p.id().equals(id)).findFirst().orElse(null);
    }

    private void remove(String actor, UUID id) {
        if (db.sql("delete from risk_profile where id=:id and trader_id=:actor")
                .param("id", id).param("actor", actor).update() == 0) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        }
    }

    @PostMapping("/profiles/{id}/delete")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Transactional
    void delete(Principal user, @PathVariable UUID id) {
        var actor = risk.actor(user);
        risk.lockSettings(actor);
        var saved = find(user, id);
        if (saved == null) throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        remove(actor, id);
        versions.append(actor, "DELETE", id, saved.name(), saved.limits(), null, null);
    }

    record Update(Limits live, Limits saved) {}

    @PostMapping("/profiles/{id}/update")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Transactional
    void update(Principal user, @PathVariable UUID id, @RequestBody Update input) {
        var actor = lockCurrent(user, input.live());
        var saved = find(user, id);
        if (saved == null) throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        if (!saved.limits().equals(input.saved())) throw new ResponseStatusException(HttpStatus.CONFLICT);
        var current = risk.limits(user);
        if (saved.limits().equals(current)) return;
        remove(actor, id);
        store(actor, id, saved.name(), current);
        versions.append(actor, "UPDATE", id, saved.name(), saved.limits(), current, null);
    }

    @GetMapping("/versions")
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    RiskVersions.Page history(Principal user, @RequestParam(required = false) Long before) {
        return versions.page(risk.actor(user), before == null ? Long.MAX_VALUE : before);
    }

    @PostMapping("/versions/search")
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    RiskVersions.Page search(Principal user, @RequestBody RiskVersions.Search filter) {
        return versions.search(risk.actor(user), filter);
    }

    @PostMapping("/versions/{id}/annotation")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Transactional
    void annotate(Principal user, @PathVariable UUID id, @RequestBody RiskVersions.Annotation input) {
        String actor = risk.actor(user);
        versions.lockLibrary(actor);
        versions.annotate(actor, id, input);
        db.sql("""
                update risk_history_undo set id=gen_random_uuid(),changes=null where trader_id=:actor and collection_id is null
                and changes->'rows' @> jsonb_build_array(jsonb_build_object('id',cast(:id as text)))
                """).param("actor", actor).param("id", id).update();
    }

    record Restore(String side, long head, Limits expected) {}

    private RuleInput ruleInput(ExposureMonitor.Rule rule) {
        return new RuleInput(rule.scope(), rule.subject(),
                rule.percentLimit() == null ? null : BigDecimal.valueOf(rule.percentLimit()),
                rule.notifyBreach(), rule.notifyRecovery());
    }

    @PostMapping("/versions/{id}/restore")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Transactional
    void restore(Principal user, @PathVariable UUID id, @RequestBody Restore input) {
        var actor = risk.actor(user);
        risk.lockSettings(actor);
        var change = versions.find(actor, id);
        var target = "before".equals(input.side()) ? change.before()
                : "after".equals(input.side()) ? change.after() : null;
        if (target == null) throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        if (versions.head(actor) != input.head()) throw new ResponseStatusException(HttpStatus.CONFLICT);
        var source = new RiskVersions.Source(change.version(), input.side());
        if (change.profileId() == null) {
            var current = risk.limits(user);
            if (!current.equals(input.expected())) throw new ResponseStatusException(HttpStatus.CONFLICT);
            var defaults = new LimitInput(BigDecimal.valueOf(target.marketPercent()),
                    BigDecimal.valueOf(target.categoryPercent()), BigDecimal.valueOf(target.totalShares()));
            replace(user, actor, new Batch(current, defaults, target.rules().stream().map(this::ruleInput).toList()), source);
            return;
        }
        var saved = find(user, change.profileId());
        var previous = saved == null ? null : saved.limits();
        if (!Objects.equals(previous, input.expected())) throw new ResponseStatusException(HttpStatus.CONFLICT);
        for (var rule : target.rules()) risk.validateRule(ruleInput(rule));
        if (saved == null) checkName(actor, change.profileName());
        else remove(actor, saved.id());
        store(actor, change.profileId(), change.profileName(), target);
        versions.append(actor, "ROLLBACK", change.profileId(), change.profileName(), previous, target, source);
    }

    @PostMapping("/batch")
    @Transactional
    Limits apply(Principal user, @RequestBody Batch input) {
        if (input.defaults() == null || input.rules() == null) throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        var actor = lockCurrent(user, input.expected());
        return replace(user, actor, input, null);
    }

    private Limits replace(Principal user, String actor, Batch input, RiskVersions.Source source) {
        var seen = new HashSet<RuleKey>();
        db.sql("delete from exposure_rule where trader_id=:actor").param("actor", actor).update();
        for (var rule : input.rules()) {
            if (rule == null || !seen.add(new RuleKey(rule.scope(), rule.subject()))) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Check for duplicate rules.");
            }
            risk.writeRule(actor, rule);
        }
        // Evaluate the monitor once against the complete replacement, in this transaction.
        return risk.writeDefaults(user, actor, input.defaults(), input.expected(), "BATCH", source);
    }
}
