package com.projectforecast.web;

import java.security.Principal;
import java.util.Arrays;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.UUID;

import com.projectforecast.web.PortfolioRiskApi.Limits;
import com.projectforecast.web.RiskVersions.Annotation;
import com.projectforecast.web.RiskVersions.Search;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.json.JsonMapper;

@RestController
@Profile("local-web")
@RequestMapping("/api/portfolio/risk/versions")
class RiskHistoryLibrary {
    private static final JsonMapper JSON = new JsonMapper();
    private final JdbcClient db;
    private final PortfolioRiskApi risk;
    private final RiskVersions versions;

    RiskHistoryLibrary(JdbcClient db, PortfolioRiskApi risk, RiskVersions versions) {
        this.db = db;
        this.risk = risk;
        this.versions = versions;
    }

    record Collection(UUID id, String name, long count) {}
    record Saved(UUID id, String name, Search criteria) {}
    record Library(List<Collection> collections, List<Saved> filters) {}
    record Create(String name, Search criteria) {}
    record Pick(UUID id, Long revision) {}
    record Batch(List<Pick> picks, UUID collection, String tags, Boolean remove) {}
    record Row(long version, java.time.Instant recordedAt, String action, String profileName,
               Limits before, Limits after, Long sourceVersion, String sourceSide) {}

    @GetMapping("/library")
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    Library library(Principal user) {
        String actor = risk.actor(user);
        var collections = db.sql("""
                select c.id,c.name,count(m.version) from risk_history_collection c
                left join risk_history_member m on m.trader_id=c.trader_id and m.collection_id=c.id
                where c.trader_id=:actor group by c.trader_id,c.id order by lower(c.name)
                """).param("actor", actor).query((r, i) ->
                new Collection(r.getObject(1, UUID.class), r.getString(2), r.getLong(3))).list();
        var filters = db.sql("select id,name,criteria from risk_history_filter where trader_id=:actor order by lower(name)")
                .param("actor", actor).query((r, i) -> new Saved(r.getObject(1, UUID.class), r.getString(2),
                        JSON.readValue(r.getString(3), Search.class))).list();
        return new Library(collections, filters);
    }

    // Serialize library quotas and membership changes without creating exposure settings.
    private String writer(Principal user) {
        var actor = risk.actor(user);
        db.sql("select pg_advisory_xact_lock(hashtextextended(:actor, 427))")
                .param("actor", actor).query((rs, i) -> true).single();
        return actor;
    }

    private void requireCollection(String actor, UUID id) {
        if (db.sql("select 1 from risk_history_collection where trader_id=:actor and id=:id")
                .param("actor", actor).param("id", id).query(Integer.class).optional().isEmpty())
            throw new ResponseStatusException(HttpStatus.NOT_FOUND);
    }

    @PostMapping("/library")
    @Transactional
    UUID create(Principal user, @RequestBody Create input) {
        var actor = writer(user);
        String name = input.name() == null ? "" : input.name().strip();
        if (name.isEmpty() || name.length() > 60 || name.codePoints().anyMatch(Character::isISOControl))
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        var filter = input.criteria();
        if (filter != null) {
            if (filter.before() != null) throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
            if (filter.collection() != null) requireCollection(actor, filter.collection());
            versions.search(actor, filter, 1);
        }
        var id = UUID.randomUUID();
        var insert = db.sql(filter == null ? """
                insert into risk_history_collection(trader_id,id,name)
                select :actor,:id,:name where (select count(*) from risk_history_collection where trader_id=:actor)<20
                on conflict do nothing
                """ : """
                insert into risk_history_filter(trader_id,id,name,criteria,collection_id)
                select :actor,:id,:name,cast(:criteria as jsonb),cast(:collection as uuid)
                where (select count(*) from risk_history_filter where trader_id=:actor)<20 on conflict do nothing
                """).param("actor", actor).param("id", id).param("name", name);
        if (filter != null) insert.param("criteria", JSON.writeValueAsString(filter)).param("collection", filter.collection());
        if (insert.update() != 1) throw new ResponseStatusException(HttpStatus.CONFLICT);
        return id;
    }

    @PostMapping("/library/{kind}/{id}/delete")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Transactional
    void delete(Principal user, @PathVariable String kind, @PathVariable UUID id) {
        String actor = writer(user);
        if ("collection".equals(kind) && db.sql("select count(*) from risk_history_filter where trader_id=:actor and collection_id=:id")
                .param("actor", actor).param("id", id).query(Long.class).single() > 0)
            throw new ResponseStatusException(HttpStatus.CONFLICT);
        String sql = switch (kind) {
            case "collection" -> "delete from risk_history_collection where trader_id=:actor and id=:id";
            case "filter" -> "delete from risk_history_filter where trader_id=:actor and id=:id";
            default -> throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        };
        if (db.sql(sql).param("actor", actor).param("id", id).update() != 1)
            throw new ResponseStatusException(HttpStatus.NOT_FOUND);
    }

    @PostMapping("/bulk")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Transactional
    void bulk(Principal user, @RequestBody Batch batch) {
        var actor = writer(user);
        var picks = batch.picks();
        if (batch.remove() == null || picks == null || picks.isEmpty() || picks.size() > 50 ||
                picks.stream().anyMatch(p -> p == null || p.id() == null || p.revision() == null || p.revision() < 0) ||
                picks.stream().map(Pick::id).distinct().count() != picks.size())
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        var tags = RiskVersions.tags(batch.tags());
        if ((batch.collection() == null) == tags.isEmpty()) throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        if (batch.collection() != null) requireCollection(actor, batch.collection());
        for (var pick : picks.stream().sorted(Comparator.comparing(Pick::id)).toList()) {
            var change = versions.find(actor, pick.id());
            if (batch.collection() != null) {
                db.sql(batch.remove() ? """
                        delete from risk_history_member where trader_id=:actor and collection_id=:id and version=:version
                        """ : """
                        insert into risk_history_member(trader_id,collection_id,version)
                        values (:actor,:id,:version) on conflict do nothing
                        """).param("actor", actor).param("id", batch.collection()).param("version", change.version()).update();
                continue;
            }
            var old = change.annotation();
            if (!old.revision().equals(pick.revision())) throw new ResponseStatusException(HttpStatus.CONFLICT);
            var updated = new LinkedHashSet<String>();
            if (!old.tags().isEmpty()) updated.addAll(Arrays.asList(old.tags().split(",")));
            var requested = Arrays.asList(tags.split(","));
            if (batch.remove()) updated.removeAll(requested);
            else updated.addAll(requested);
            String next = String.join(",", updated);
            if (!old.tags().equals(next)) versions.annotate(actor, pick.id(),
                    new Annotation(old.revision(), old.bookmarked(), old.note(), next));
        }
    }

    @PostMapping("/report")
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    List<Row> report(Principal user, @RequestBody Search filter) {
        var actor = risk.actor(user);
        if (filter.before() != null) throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        var page = versions.search(actor, filter, 1000);
        if (page.nextBefore() != null) throw new ResponseStatusException(HttpStatus.PAYLOAD_TOO_LARGE);
        return page.changes().stream().map(c -> new Row(c.version(), c.recordedAt(), c.action(), c.profileName(),
                c.before(), c.after(), c.sourceVersion(), c.sourceSide())).toList();
    }
}
