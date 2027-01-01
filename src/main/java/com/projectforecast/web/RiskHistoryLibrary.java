package com.projectforecast.web;

import java.security.Principal;
import java.util.List;
import java.util.UUID;

import com.projectforecast.web.PortfolioRiskApi.Limits;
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
    private final RiskBulk bulk;
    private final BulkActivity activity;
    private final CollectionTracking tracking;

    RiskHistoryLibrary(JdbcClient db, PortfolioRiskApi risk, RiskVersions versions, RiskBulk bulk, BulkActivity activity,
                       CollectionTracking tracking) {
        this.tracking = tracking;
        this.activity = activity;
        this.bulk = bulk;
        this.db = db;
        this.risk = risk;
        this.versions = versions;
    }

    record Collection(UUID id, String name, long count) {}
    record Saved(UUID id, String name, Search criteria) {}
    record Library(List<Collection> collections, List<Saved> filters, RiskBulk.Undo undo) {}
    record Create(String name, Search criteria) {}
    record Pick(UUID id, Long revision) {}
    record Batch(List<Pick> picks, UUID collection, String tags, Boolean remove) {}
    record Row(long version, java.time.Instant recordedAt, String action, String profileName,
               Limits before, Limits after, Long sourceVersion, String sourceSide) {}

    @GetMapping("/library/collection/{id}/analytics")
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    List<BulkActivity.Day> analytics(Principal user, @PathVariable UUID id, @RequestParam int days) {
        return activity.analytics(risk.actor(user), id, days);
    }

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
        return new Library(collections, filters, bulk.latest(actor));
    }

    // Serialize library quotas and membership changes without creating exposure settings.
    private String writer(Principal user) {
        var actor = risk.actor(user);
        versions.lockLibrary(actor);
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
        return insert(writer(user), validName(input.name()), input.criteria());
    }

    private static String validName(String raw) {
        String name = raw == null ? "" : raw.strip();
        if (name.isEmpty() || name.length() > 60 || name.codePoints().anyMatch(Character::isISOControl))
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        return name;
    }

    private UUID insert(String actor, String name, Search filter) {
        if (filter != null) {
            if (filter.before() != null) throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
            if (filter.collection() != null) requireCollection(actor, filter.collection());
            versions.search(actor, filter, 1);
        }
        var id = UUID.randomUUID();
        var insert = db.sql(filter == null ? """
                insert into risk_history_collection(trader_id,id,name,tracked_from)
                select :actor,:id,:name,:tracked where (select count(*) from risk_history_collection where trader_id=:actor)<20
                on conflict do nothing
                """ : """
                insert into risk_history_filter(trader_id,id,name,criteria,collection_id)
                select :actor,:id,:name,cast(:criteria as jsonb),cast(:collection as uuid)
                where (select count(*) from risk_history_filter where trader_id=:actor)<20 on conflict do nothing
                """).param("actor", actor).param("id", id).param("name", name);
        if (filter != null) insert.param("criteria", JSON.writeValueAsString(filter)).param("collection", filter.collection());
        else insert.param("tracked", activity.now());
        if (insert.update() != 1) throw new ResponseStatusException(HttpStatus.CONFLICT);
        return id;
    }

    record Edit(String operation, String expectedName, String name) {}
    record Member(long version, java.time.Instant recordedAt, String action, String profileName) {}
    record Preview(List<Member> members, Long nextBefore) {}
    private record Source(String name, Search criteria) {}

    private Source source(String actor, String kind, UUID id) {
        String sql = switch (kind) {
            case "collection" -> "select name,null from risk_history_collection where trader_id=:actor and id=:id";
            case "filter" -> "select name,criteria from risk_history_filter where trader_id=:actor and id=:id";
            default -> throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        };
        return db.sql(sql).param("actor", actor).param("id", id).query((r, i) ->
                new Source(r.getString(1), r.getString(2) == null ? null : JSON.readValue(r.getString(2), Search.class)))
                .optional().orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
    }

    @GetMapping("/library/{kind}/{id}/preview")
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    Preview preview(Principal user, @PathVariable String kind, @PathVariable UUID id,
                    @RequestParam(required = false) Long before) {
        String actor = risk.actor(user);
        var f = source(actor, kind, id).criteria();
        var query = f == null
                ? new Search("", "", "", null, null, before, null, null, null, null, id)
                : new Search(f.text(), f.target(), f.action(), f.from(), f.to(), before,
                        f.bookmarked(), f.hasNote(), f.tags(), f.matchAll(), f.collection());
        var page = versions.search(actor, query);
        return new Preview(page.changes().stream().map(c ->
                new Member(c.version(), c.recordedAt(), c.action(), c.profileName())).toList(), page.nextBefore());
    }

    @GetMapping("/library/shortcuts")
    List<CollectionTracking.Shortcut> shortcuts(Principal user) {
        return tracking.shortcuts(risk.actor(user));
    }

    @PostMapping("/library/shortcuts")
    @Transactional
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void saveShortcut(Principal user, @RequestBody CollectionTracking.Save pair) {
        var actor = writer(user);
        if (pair.left() == null || pair.right() == null || pair.left().equals(pair.right()))
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        requireCollection(actor, pair.left());
        requireCollection(actor, pair.right());
        tracking.save(actor, pair);
    }

    @PostMapping("/library/shortcuts/{id}/review")
    @Transactional
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void reviewShortcut(Principal user, @PathVariable UUID id, @RequestBody CollectionTracking.Cursor cursor) {
        tracking.review(writer(user), id, cursor.through());
    }

    @PostMapping("/library/shortcuts/{id}/remove")
    @Transactional
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void removeShortcut(Principal user, @PathVariable UUID id) {
        tracking.remove(writer(user), id);
    }

    @GetMapping("/library/alerts")
    List<CollectionTracking.Alert> alerts(Principal user) {
        return tracking.alerts(risk.actor(user));
    }

    @GetMapping("/library/alerts/history")
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    CollectionTracking.Page alertHistory(Principal user, @ModelAttribute CollectionTracking.Filter filter) {
        var actor = risk.actor(user);
        if (filter.collection() != null) requireCollection(actor, filter.collection());
        return tracking.history(actor, filter);
    }

    @GetMapping("/library/alerts/report")
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    List<CollectionTracking.ReportRow> alertReport(Principal user, @ModelAttribute CollectionTracking.Filter filter) {
        var actor = risk.actor(user);
        if (filter.collection() != null) requireCollection(actor, filter.collection());
        return tracking.report(actor, filter);
    }

    @PostMapping("/library/alerts/{id}/snooze")
    @Transactional
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void snooze(Principal user, @PathVariable UUID id, @RequestBody CollectionTracking.Snooze request) {
        tracking.snooze(writer(user), id, request.hours());
    }

    @PostMapping("/library/alerts/{id}/digest")
    @Transactional
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void schedule(Principal user, @PathVariable UUID id, @RequestBody CollectionTracking.Schedule request) {
        tracking.schedule(writer(user), id, request.digest());
    }

    @PostMapping("/library/alerts/{id}")
    @Transactional
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void configureAlert(Principal user, @PathVariable UUID id, @RequestBody CollectionTracking.Preference preference) {
        tracking.configure(writer(user), id, preference.mode());
    }

    @PostMapping("/library/alerts/{id}/acknowledge")
    @Transactional
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void acknowledgeAlert(Principal user, @PathVariable UUID id, @RequestBody CollectionTracking.Cursor cursor) {
        tracking.acknowledge(writer(user), id, cursor.through());
    }

    record Pair(UUID left, UUID right) {}
    record Membership(Member member, boolean left, boolean right) {}
    record Comparison(String leftName, String rightName, List<Membership> rows, long through) {}

    @PostMapping("/library/compare")
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    Comparison compare(Principal user, @RequestBody Pair pair) {
        return comparison(risk.actor(user), pair);
    }

    private Comparison comparison(String actor, Pair pair) {
        if (pair == null || pair.left() == null || pair.right() == null || pair.left().equals(pair.right()))
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        var left = source(actor, "collection", pair.left());
        var right = source(actor, "collection", pair.right());
        var rows = db.sql("""
                select c.version,c.recorded_at,c.action,c.profile_name,
                       bool_or(m.collection_id=:a) as in_a,bool_or(m.collection_id=:b) as in_b
                from risk_history_member m join risk_settings_change c using (trader_id,version)
                where m.trader_id=:actor and m.collection_id in (:a,:b)
                group by c.trader_id,c.version order by c.version desc limit 1001
                """).param("actor", actor).param("a", pair.left()).param("b", pair.right())
                .query((r, i) -> new Membership(new Member(r.getLong("version"),
                        r.getObject("recorded_at", java.time.OffsetDateTime.class).toInstant(),
                        r.getString("action"), r.getString("profile_name")), r.getBoolean("in_a"), r.getBoolean("in_b")))
                .list();
        if (rows.size() > 1000) throw new ResponseStatusException(HttpStatus.PAYLOAD_TOO_LARGE);
        return new Comparison(left.name(), right.name(), rows, tracking.head(actor));
    }

    enum Mode { MERGE, SYNC }
    record Transfer(Pair pair, Mode mode) {}
    record Step(long version, boolean source, boolean before, boolean after) {}
    record TransferPlan(Transfer request, String sourceName, String targetName, List<Step> rows,
                        UUID generation, boolean replacesUndo) {}
    record Confirmation(TransferPlan plan, boolean acceptRemovals) {}

    private TransferPlan prepare(String actor, Transfer request) {
        if (request == null || request.mode() == null) throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        var snapshot = comparison(actor, request.pair());
        var rows = snapshot.rows().stream().map(m -> new Step(m.member().version(), m.left(), m.right(),
                m.left() || (request.mode() == Mode.MERGE && m.right()))).toList();
        return new TransferPlan(request, snapshot.leftName(), snapshot.rightName(), rows,
                bulk.generation(actor), bulk.latest(actor) != null);
    }

    @PostMapping("/library/transfer/preview")
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    TransferPlan previewTransfer(Principal user, @RequestBody Transfer request) {
        return prepare(risk.actor(user), request);
    }

    @PostMapping("/library/transfer")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Transactional
    void transfer(Principal user, @RequestBody Confirmation input) {
        String actor = writer(user);
        if (input.plan() == null) throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        var plan = prepare(actor, input.plan().request());
        if (!plan.equals(input.plan())) throw new ResponseStatusException(HttpStatus.CONFLICT);
        if (!input.acceptRemovals() && plan.rows().stream().anyMatch(s -> s.before() && !s.after()))
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        bulk.transfer(actor, plan);
    }

    @PostMapping("/library/{kind}/{id}/manage")
    @Transactional
    UUID manage(Principal user, @PathVariable String kind, @PathVariable UUID id, @RequestBody Edit edit) {
        String actor = writer(user);
        var original = source(actor, kind, id);
        if (!original.name().equals(edit.expectedName())) throw new ResponseStatusException(HttpStatus.CONFLICT);
        String name = validName(edit.name());
        if ("duplicate".equals(edit.operation())) {
            UUID copy = insert(actor, name, original.criteria());
            if ("collection".equals(kind)) {
                db.sql("""
                        insert into risk_history_member(trader_id,collection_id,version)
                        select trader_id,:copy,version from risk_history_member
                        where trader_id=:actor and collection_id=:id
                        """).param("copy", copy).param("actor", actor).param("id", id).update();
            }
            return copy;
        }
        if (!"rename".equals(edit.operation())) throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        String table = "collection".equals(kind) ? "risk_history_collection" : "risk_history_filter";
        int updated = db.sql("""
                update %s set name=:name where trader_id=:actor and id=:id
                and not exists (select 1 from %s where trader_id=:actor and id<>:id and lower(name)=lower(:name))
                """.formatted(table, table)).param("name", name).param("actor", actor).param("id", id).update();
        if (updated != 1) throw new ResponseStatusException(HttpStatus.CONFLICT);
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
        if ("collection".equals(kind)) db.sql("""
                update risk_history_undo set id=gen_random_uuid(),collection_id=null,changes=null
                where trader_id=:actor and collection_id=:id
                """).param("actor", actor).param("id", id).update();
        if (db.sql(sql).param("actor", actor).param("id", id).update() != 1)
            throw new ResponseStatusException(HttpStatus.NOT_FOUND);
    }

    @PostMapping("/bulk/activity")
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    BulkActivity.Page activity(Principal user, @RequestBody BulkActivity.Filter filter,
                               @RequestParam(defaultValue = "false") boolean report) {
        return activity.read(risk.actor(user), filter, report);
    }

    @PostMapping("/bulk/preview")
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    RiskBulk.Plan review(Principal user, @RequestBody Batch batch) {
        return bulk.plan(risk.actor(user), batch);
    }

    @PostMapping("/bulk")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Transactional
    void confirm(Principal user, @RequestBody RiskBulk.Plan reviewed) {
        bulk.confirm(writer(user), reviewed);
    }

    @PostMapping("/bulk/undo/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Transactional
    void undo(Principal user, @PathVariable UUID id) {
        bulk.undo(writer(user), id);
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
