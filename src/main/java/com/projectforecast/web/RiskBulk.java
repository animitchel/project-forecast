package com.projectforecast.web;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.UUID;

import com.projectforecast.web.RiskHistoryLibrary.Batch;
import com.projectforecast.web.RiskHistoryLibrary.Pick;
import com.projectforecast.web.RiskVersions.Annotation;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.json.JsonMapper;

@Service
@Profile("local-web")
class RiskBulk {
    private static final JsonMapper JSON = new JsonMapper();
    private final JdbcClient db;
    private final RiskVersions versions;

    private final BulkActivity activity;

    RiskBulk(JdbcClient db, RiskVersions versions, BulkActivity activity) {
        this.activity = activity;
        this.db = db;
        this.versions = versions;
    }

    record Difference(UUID id, long version, long revision, String before, String after, boolean overflow) {}
    record Plan(Batch batch, String collectionName, List<Difference> rows, UUID previous, boolean replacesUndo) {}
    record Undo(UUID id, UUID collection, String collectionName, boolean remove, List<Difference> rows, String operation) {}

    Undo latest(String actor) {
        return db.sql("""
                select u.id,u.collection_id,c.name,u.changes from risk_history_undo u
                left join risk_history_collection c on c.trader_id=u.trader_id and c.id=u.collection_id
                where u.trader_id=:actor and u.changes is not null
                """).param("actor", actor).query((r, i) -> {
                    var saved = JSON.readValue(r.getString(4), Undo.class);
                    return new Undo(r.getObject(1, UUID.class), r.getObject(2, UUID.class),
                            r.getString(3), saved.remove(), saved.rows(), saved.operation());
                }).optional().orElse(null);
    }

    private boolean member(String actor, UUID collection, long version) {
        return db.sql("""
                select exists(select 1 from risk_history_member
                where trader_id=:actor and collection_id=:collection and version=:version)
                """).param("actor", actor).param("collection", collection).param("version", version)
                .query(Boolean.class).single();
    }

    Plan plan(String actor, Batch batch) {
        if (batch == null) throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        var picks = batch.picks();
        if (batch.remove() == null || picks == null || picks.isEmpty() || picks.size() > 50 ||
                picks.stream().anyMatch(p -> p == null || p.id() == null || p.revision() == null || p.revision() < 0) ||
                picks.stream().map(Pick::id).distinct().count() != picks.size())
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        var tags = RiskVersions.tags(batch.tags());
        if ((batch.collection() == null) == tags.isEmpty()) throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        String name = batch.collection() == null ? null : db.sql("""
                select name from risk_history_collection where trader_id=:actor and id=:id
                """).param("actor", actor).param("id", batch.collection()).query(String.class).optional()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
        var rows = new ArrayList<Difference>();
        for (var pick : picks) {
            var change = versions.find(actor, pick.id());
            if (batch.collection() != null) {
                boolean present = member(actor, batch.collection(), change.version());
                rows.add(new Difference(pick.id(), change.version(), 0, Boolean.toString(present),
                        Boolean.toString(!batch.remove()), false));
            } else {
                var old = change.annotation();
                if (!old.revision().equals(pick.revision())) throw new ResponseStatusException(HttpStatus.CONFLICT);
                var updated = new LinkedHashSet<String>();
                if (!old.tags().isEmpty()) updated.addAll(Arrays.asList(old.tags().split(",")));
                var requested = Arrays.asList(tags.split(","));
                if (batch.remove()) updated.removeAll(requested);
                else updated.addAll(requested);
                rows.add(new Difference(pick.id(), change.version(), old.revision(), old.tags(),
                        String.join(",", updated), updated.size() > 8));
            }
        }
        rows.sort(Comparator.comparingLong(Difference::version).reversed());
        return new Plan(new Batch(picks, batch.collection(), tags, batch.remove()), name, rows,
                generation(actor), latest(actor) != null);
    }

    UUID generation(String actor) {
        return db.sql("select id from risk_history_undo where trader_id=:actor")
                .param("actor", actor).query(UUID.class).optional().orElse(null);
    }

    void transfer(String actor, RiskHistoryLibrary.TransferPlan plan) {
        var changes = plan.rows().stream().filter(s -> s.before() != s.after()).map(s ->
                new Difference(null, s.version(), 0, Boolean.toString(s.before()), Boolean.toString(s.after()), false)).toList();
        if (changes.isEmpty()) return;
        save(actor, new Undo(UUID.randomUUID(), plan.request().pair().right(), plan.targetName(), false,
                changes, plan.request().mode().name() + "_MEMBERS"));
    }

    // Both writes run under the library writer lock in the caller's transaction.
    void confirm(String actor, Plan reviewed) {
        var current = plan(actor, reviewed.batch());
        if (!current.equals(reviewed)) throw new ResponseStatusException(HttpStatus.CONFLICT);
        if (current.rows().stream().anyMatch(Difference::overflow))
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        var changed = current.rows().stream().filter(d -> !d.before().equals(d.after())).toList();
        if (changed.isEmpty()) return;
        var undo = new Undo(UUID.randomUUID(), current.batch().collection(), current.collectionName(),
                current.batch().remove(), changed, null);
        save(actor, undo);
    }

    private void save(String actor, Undo undo) {
        apply(actor, undo, false);
        activity.append(actor, undo, false);
        clear(actor);
        db.sql("""
                insert into risk_history_undo(trader_id,id,collection_id,changes)
                values (:actor,:id,:collection,cast(:changes as jsonb))
                """).param("actor", actor).param("id", undo.id()).param("collection", undo.collection())
                .param("changes", JSON.writeValueAsString(undo)).update();
    }

    void undo(String actor, UUID id) {
        var undo = latest(actor);
        if (undo == null || !undo.id().equals(id)) throw new ResponseStatusException(HttpStatus.CONFLICT);
        apply(actor, undo, true);
        activity.append(actor, undo, true);
        db.sql("update risk_history_undo set id=gen_random_uuid(),collection_id=null,changes=null where trader_id=:actor")
                .param("actor", actor).update();
    }

    private void clear(String actor) {
        db.sql("delete from risk_history_undo where trader_id=:actor").param("actor", actor).update();
    }

    private void apply(String actor, Undo action, boolean reverse) {
        if (action.collection() != null) {
            for (boolean add : List.of(true, false)) {
                var numbers = action.rows().stream().filter(row ->
                        Boolean.parseBoolean(reverse ? row.before() : row.after()) == add)
                        .map(Difference::version).toList();
                if (numbers.isEmpty()) continue;
                int writes = db.sql(add ? """
                        insert into risk_history_member(trader_id,collection_id,version)
                        select trader_id,:id,version from risk_settings_change
                        where trader_id=:actor and version in (:versions) on conflict do nothing
                        """ : """
                        delete from risk_history_member where trader_id=:actor and collection_id=:id and version in (:versions)
                        """).param("actor", actor).param("id", action.collection()).param("versions", numbers).update();
                if (writes != numbers.size()) throw new ResponseStatusException(HttpStatus.CONFLICT);
            }
            return;
        }
        for (var row : action.rows()) {
            String from = reverse ? row.after() : row.before();
            String to = reverse ? row.before() : row.after();
            var annotation = versions.find(actor, row.id()).annotation();
            if (annotation.revision() != row.revision() + (reverse ? 1 : 0) || !annotation.tags().equals(from))
                throw new ResponseStatusException(HttpStatus.CONFLICT);
            versions.annotate(actor, row.id(), new Annotation(annotation.revision(), annotation.bookmarked(),
                    annotation.note(), to));
        }
    }
}
