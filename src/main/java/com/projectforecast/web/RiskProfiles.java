package com.projectforecast.web;

import java.security.Principal;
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
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
@Profile("local-web")
@RequestMapping("/api/portfolio/risk")
class RiskProfiles {
    private final JdbcClient db;
    private final PortfolioRiskApi risk;

    RiskProfiles(JdbcClient db, PortfolioRiskApi risk) {
        this.db = db;
        this.risk = risk;
    }

    record Saved(UUID id, String name, Limits limits) {}
    record Snapshot(String name, Limits expected) {}
    record Batch(Limits expected, LimitInput defaults, List<RuleInput> rules) {}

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
        if (db.sql("""
                select count(*)>=10 or coalesce(bool_or(lower(name)=lower(:name)),false)
                from risk_profile where trader_id=:actor
                """).param("actor", actor).param("name", name).query(Boolean.class).single()) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Use a unique name and keep at most ten profiles.");
        }
        var id = UUID.randomUUID();
        db.sql("""
                insert into risk_profile(id,trader_id,name,market_percent,category_percent,total_shares)
                select :id,trader_id,:name,market_percent,category_percent,total_shares
                from exposure_limits where trader_id=:actor
                """).param("actor", actor).param("id", id).param("name", name).update();
        db.sql("""
                insert into risk_profile_rule(profile_id,scope,subject,percent_limit,notify_breach,notify_recovery)
                select :id,scope,subject,percent_limit,notify_breach,notify_recovery
                from exposure_rule where trader_id=:actor
                """).param("actor", actor).param("id", id).update();
    }

    @PostMapping("/profiles/{id}/delete")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void delete(Principal user, @PathVariable UUID id) {
        if (db.sql("delete from risk_profile where id=:id and trader_id=:actor")
                .param("id", id).param("actor", risk.actor(user)).update() == 0) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        }
    }

    @PostMapping("/batch")
    @Transactional
    Limits apply(Principal user, @RequestBody Batch input) {
        if (input.defaults() == null || input.rules() == null) throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        var actor = lockCurrent(user, input.expected());
        var seen = new HashSet<RuleKey>();
        db.sql("delete from exposure_rule where trader_id=:actor").param("actor", actor).update();
        for (var rule : input.rules()) {
            if (rule == null || !seen.add(new RuleKey(rule.scope(), rule.subject()))) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Check for duplicate rules.");
            }
            risk.writeRule(actor, rule);
        }
        // Evaluate the monitor once against the complete replacement, in this transaction.
        return risk.saveLimits(user, input.defaults());
    }
}
