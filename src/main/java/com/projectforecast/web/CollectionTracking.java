package com.projectforecast.web;

import java.time.Clock;
import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.temporal.TemporalAdjusters;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpStatus;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

@Service
@Profile("local-web")
class CollectionTracking {
    enum Mode { OFF, ADDITIONS, REMOVALS, BOTH }
    record Preference(Mode mode) {}
    record Cursor(Long through) {}
    record Save(UUID left, UUID right, Long through) {}
    record Shortcut(UUID id, UUID left, UUID right, long addedA, long removedA, long addedB, long removedB) {}
    enum Digest { OFF, DAILY, WEEKLY }
    enum Direction { ADDITIONS, REMOVALS }
    record Snooze(Integer hours) {}
    record Schedule(Digest digest) {}
    record Alert(UUID id, String name, Mode mode, long added, long removed, long through,
                 Instant snoozedUntil, Digest digest, long events, long digestAdded, long digestRemoved) {}
    record Filter(UUID collection, Direction direction, Boolean unread, Boolean undo,
                  @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
                  @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to, Long before) {}
    record Event(long entry, String name, Instant recordedAt, boolean undo, int added, int removed, boolean unread) {}
    record Summary(long total, long unread, long undos, long added, long removed, long days) {}
    record Page(List<Event> events, Long next, Summary summary) {}
    record ReportRow(String timeWat, boolean undo, int added, int removed, boolean unread) {}
    private record Matches(String sql, Map<String, Object> params) {}

    private static final ZoneId LAGOS = ZoneId.of("Africa/Lagos");
    private final Clock clock;

    private final JdbcClient db;

    CollectionTracking(JdbcClient db, Clock clock) {
        this.clock = clock;
        this.db = db;
    }

    long head(String actor) {
        return db.sql("select coalesce(max(entry),0) from risk_bulk_activity where trader_id=:actor")
                .param("actor", actor).query(Long.class).single();
    }

    List<Shortcut> shortcuts(String actor) {
        return db.sql("""
                select s.id,s.a,s.b,
                       coalesce(sum(e.additions) filter(where e.collection_id=s.a),0),
                       coalesce(sum(jsonb_array_length(e.versions)-e.additions) filter(where e.collection_id=s.a),0),
                       coalesce(sum(e.additions) filter(where e.collection_id=s.b),0),
                       coalesce(sum(jsonb_array_length(e.versions)-e.additions) filter(where e.collection_id=s.b),0)
                from risk_comparison_shortcut s left join risk_bulk_activity e
                  on e.trader_id=s.trader_id and e.collection_id in (s.a,s.b)
                  and e.entry>s.reviewed and e.additions is not null
                where s.trader_id=:actor group by s.trader_id,s.id order by s.id
                """).param("actor", actor).query((r, i) -> new Shortcut(r.getObject(1, UUID.class),
                        r.getObject(2, UUID.class), r.getObject(3, UUID.class), r.getLong(4), r.getLong(5),
                        r.getLong(6), r.getLong(7))).list();
    }

    List<Alert> alerts(String actor) {
        var now = OffsetDateTime.now(clock);
        var today = now.atZoneSameInstant(LAGOS).toLocalDate();
        var monday = today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));
        return db.sql("""
                with settings as (
                    select id,name,alert_mode,acknowledged,digest,
                           case when snoozed_until>:now then snoozed_until end as paused,
                           case digest when 'DAILY' then cast(:today as timestamptz) when 'WEEKLY' then cast(:monday as timestamptz) end as since
                    from risk_history_collection where trader_id=:actor
                )
                select c.id,c.name,c.alert_mode,
                       coalesce(sum(e.added) filter(where e.entry>c.acknowledged),0),
                       coalesce(sum(e.removed) filter(where e.entry>c.acknowledged),0),
                       greatest(max(e.entry),c.acknowledged),c.paused,c.digest,
                       count(e.entry) filter(where e.recorded_at>=c.since),
                       coalesce(sum(e.added) filter(where e.recorded_at>=c.since),0),
                       coalesce(sum(e.removed) filter(where e.recorded_at>=c.since),0)
                from settings c left join risk_collection_alert e
                  on e.trader_id=:actor and e.collection_id=c.id and c.paused is null and c.alert_mode<>'OFF'
                  and (e.entry>c.acknowledged or e.recorded_at>=c.since)
                group by c.id,c.name,c.alert_mode,c.acknowledged,c.paused,c.digest,c.since order by lower(c.name)
                """).param("actor", actor).param("now", now)
                .param("today", today.atStartOfDay(LAGOS).toOffsetDateTime())
                .param("monday", monday.atStartOfDay(LAGOS).toOffsetDateTime())
                .query((r, i) -> {
                    var until = r.getObject(7, OffsetDateTime.class);
                    return new Alert(r.getObject(1, UUID.class), r.getString(2), Mode.valueOf(r.getString(3)),
                            r.getLong(4), r.getLong(5), r.getLong(6), until == null ? null : until.toInstant(),
                            Digest.valueOf(r.getString(8)), r.getLong(9), r.getLong(10), r.getLong(11));
                }).list();
    }

    void snooze(String actor, UUID id, Integer hours) {
        if (hours == null || !List.of(0, 1, 24, 168).contains(hours))
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        require(db.sql("""
                update risk_history_collection set snoozed_until=:until
                where trader_id=:actor and id=:id and alert_mode<>'OFF'
                """).param("actor", actor).param("id", id)
                .param("until", hours == 0 ? null : OffsetDateTime.now(clock).plusHours(hours)).update());
    }

    void schedule(String actor, UUID id, Digest digest) {
        if (digest == null) throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        require(db.sql("""
                update risk_history_collection set digest=:digest
                where trader_id=:actor and id=:id and alert_mode<>'OFF'
                """).param("actor", actor).param("id", id).param("digest", digest.name()).update());
    }

    private Matches matches(String actor, Filter filter) {
        if ((filter.before() != null && filter.before() < 1)
                || (filter.from() != null && filter.to() != null && filter.from().isAfter(filter.to())))
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        var sql = new StringBuilder("""
                from risk_collection_alert e join risk_history_collection c
                  on c.trader_id=e.trader_id and c.id=e.collection_id
                where e.trader_id=:actor
                """);
        var params = new HashMap<String, Object>();
        params.put("actor", actor);
        if (filter.collection() != null) {
            sql.append(" and c.id=:id");
            params.put("id", filter.collection());
        }
        if (filter.direction() != null)
            sql.append(filter.direction() == Direction.ADDITIONS ? " and e.added>0" : " and e.removed>0");
        if (filter.unread() != null) sql.append(filter.unread() ? " and e.entry>c.acknowledged" : " and e.entry<=c.acknowledged");
        if (filter.undo() != null) sql.append(filter.undo() ? " and e.undone" : " and not e.undone");
        if (filter.from() != null) {
            sql.append(" and e.recorded_at>=:start");
            params.put("start", filter.from().atStartOfDay(LAGOS).toOffsetDateTime());
        }
        if (filter.to() != null) {
            sql.append(" and e.recorded_at<:end");
            params.put("end", filter.to().plusDays(1).atStartOfDay(LAGOS).toOffsetDateTime());
        }
        return new Matches(sql.toString(), params);
    }

    Page history(String actor, Filter filter) {
        var matches = matches(actor, filter);
        var summary = db.sql("""
                select count(*),count(*) filter(where e.entry>c.acknowledged),count(*) filter(where e.undone),
                       coalesce(sum(e.added),0),coalesce(sum(e.removed),0),
                       count(distinct (e.recorded_at at time zone 'Africa/Lagos')::date)
                """ + matches.sql()).params(matches.params()).query((r, i) -> new Summary(
                        r.getLong(1), r.getLong(2), r.getLong(3), r.getLong(4), r.getLong(5), r.getLong(6))).single();
        var sql = """
                select e.entry,c.name,e.recorded_at,e.undone,e.added,e.removed,e.entry>c.acknowledged
                """ + matches.sql();
        if (filter.before() != null) sql += " and e.entry<:before";
        var query = db.sql(sql + " order by e.entry desc limit 11").params(matches.params());
        if (filter.before() != null) query.param("before", filter.before());
        var events = query.query((r, i) -> new Event(r.getLong(1), r.getString(2),
                r.getObject(3, OffsetDateTime.class).toInstant(), r.getBoolean(4), r.getInt(5),
                r.getInt(6), r.getBoolean(7))).list();
        return events.size() > 10 ? new Page(events.subList(0, 10), events.get(9).entry(), summary)
                : new Page(events, null, summary);
    }

    List<ReportRow> report(String actor, Filter filter) {
        if (filter.before() != null) throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        var matches = matches(actor, filter);
        var rows = db.sql("""
                select to_char(e.recorded_at at time zone 'Africa/Lagos','YYYY-MM-DD HH24:MI:SS'),
                       e.undone,e.added,e.removed,e.entry>c.acknowledged
                """ + matches.sql() + " order by e.entry desc limit 1001").params(matches.params())
                .query((r, i) -> new ReportRow(r.getString(1), r.getBoolean(2), r.getInt(3),
                        r.getInt(4), r.getBoolean(5))).list();
        if (rows.size() > 1000) throw new ResponseStatusException(HttpStatus.PAYLOAD_TOO_LARGE);
        return rows;
    }

    // All writes share the library lock with bulk edits. Never consume an event newer than the displayed snapshot.
    private void validate(String actor, Long through) {
        if (through == null || through < 0 || through > head(actor))
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
    }

    void save(String actor, Save pair) {
        validate(actor, pair.through());
        if (db.sql("""
                insert into risk_comparison_shortcut(trader_id,id,a,b,reviewed)
                select :actor,gen_random_uuid(),:a,:b,:through
                where (select count(*) from risk_comparison_shortcut where trader_id=:actor)<20
                on conflict do nothing
                """).param("actor", actor).param("a", pair.left()).param("b", pair.right())
                .param("through", pair.through()).update() != 1)
            throw new ResponseStatusException(HttpStatus.CONFLICT);
    }

    void review(String actor, UUID id, Long through) {
        validate(actor, through);
        require(db.sql("""
                update risk_comparison_shortcut set reviewed=greatest(reviewed,:through)
                where trader_id=:actor and id=:id
                """).param("actor", actor).param("id", id).param("through", through).update());
    }

    void remove(String actor, UUID id) {
        require(db.sql("delete from risk_comparison_shortcut where trader_id=:actor and id=:id")
                .param("actor", actor).param("id", id).update());
    }

    void configure(String actor, UUID id, Mode mode) {
        if (mode == null) throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        require(db.sql("""
                update risk_history_collection
                set alert_mode=:mode, digest=case when :mode='OFF' then 'OFF' else digest end,
                    snoozed_until=case when :mode='OFF' then null else snoozed_until end,
                    acknowledged=case when alert_mode=:mode then acknowledged else :head end
                where trader_id=:actor and id=:id
                """).param("actor", actor).param("id", id).param("mode", mode.name()).param("head", head(actor)).update());
    }

    void acknowledge(String actor, UUID id, Long through) {
        validate(actor, through);
        require(db.sql("""
                update risk_history_collection set acknowledged=greatest(acknowledged,:through)
                where trader_id=:actor and id=:id
                """).param("actor", actor).param("id", id).param("through", through).update());
    }

    private static void require(int count) {
        if (count != 1) throw new ResponseStatusException(HttpStatus.NOT_FOUND);
    }
}
