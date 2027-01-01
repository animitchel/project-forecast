package com.projectforecast.web;

import java.time.Clock;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.UUID;
import java.util.Arrays;
import java.util.List;

import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.json.JsonMapper;

@Service
@Profile("local-web")
class BulkActivity {
    private static final JsonMapper JSON = new JsonMapper();
    private final JdbcClient db;
    private final Clock clock;

    BulkActivity(JdbcClient db, Clock clock) {
        this.db = db;
        this.clock = clock;
    }

    record Filter(String operation, Boolean undo, Long version, Long before) {}
    record Entry(long entry, Instant recordedAt, String operation, boolean undo, Long original,
                 String collectionName, List<Long> versions) {}
    record Page(List<Entry> entries, Long nextBefore) {}

    // The caller holds the trader's library lock for the entire change.
    void append(String actor, RiskBulk.Undo action, boolean reverse) {
        String operation = action.operation() != null ? action.operation()
                : (action.remove() ? "REMOVE_" : "ADD_") + (action.collection() == null ? "TAGS" : "MEMBERS");
        Integer added = action.collection() == null ? null : (int) action.rows().stream()
                .filter(row -> Boolean.parseBoolean(reverse ? row.before() : row.after())).count();
        db.sql("""
                insert into risk_bulk_activity(trader_id,entry,recorded_at,batch_id,operation,undone,collection_id,versions,additions,notification_mode)
                select :actor,coalesce(max(entry),0)+1,:now,:batch,:operation,:reverse,:collection,cast(:versions as jsonb),:added,
                       (select nullif(alert_mode,'OFF') from risk_history_collection
                        where trader_id=:actor and id=:collection)
                from risk_bulk_activity where trader_id=:actor
                """).param("actor", actor).param("now", now()).param("added", added).param("batch", action.id())
                .param("operation", operation).param("reverse", reverse).param("collection", action.collection())
                .param("versions", JSON.writeValueAsString(action.rows().stream().map(RiskBulk.Difference::version).toList()))
                .update();
    }

    OffsetDateTime now() {
        return OffsetDateTime.now(clock);
    }

    private static final ZoneId LAGOS = ZoneId.of("Africa/Lagos");
    record Day(LocalDate date, long opening, long additions, long removals, long closing,
               long operations, long undos) {}
    private record Baseline(OffsetDateTime tracked, long members) {}
    private record Counts(LocalDate date, long added, long removed, long operations, long undos) {}

    List<Day> analytics(String actor, UUID id, int days) {
        if (days != 7 && days != 30) throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        var baseline = db.sql("""
                select c.tracked_from,count(m.version) from risk_history_collection c
                left join risk_history_member m on m.trader_id=c.trader_id and m.collection_id=c.id
                where c.trader_id=:actor and c.id=:id group by c.tracked_from
                """).param("actor", actor).param("id", id)
                .query((rs, i) -> new Baseline(rs.getObject(1, OffsetDateTime.class), rs.getLong(2)))
                .optional().orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
        var today = LocalDate.now(clock.withZone(LAGOS));
        var start = today.minusDays(days - 1);
        var tracked = baseline.tracked().atZoneSameInstant(LAGOS).toLocalDate();
        if (tracked.isAfter(start)) start = tracked;
        var changes = db.sql("""
                select (recorded_at at time zone 'Africa/Lagos')::date, sum(additions),
                       sum(jsonb_array_length(versions)-additions), count(*), count(*) filter(where undone)
                from risk_bulk_activity
                where trader_id=:actor and collection_id=:id and additions is not null and recorded_at>=:start
                group by 1
                """).param("actor", actor).param("id", id).param("start", start.atStartOfDay(LAGOS).toOffsetDateTime())
                .query((rs, i) -> new Counts(rs.getObject(1, LocalDate.class), rs.getLong(2), rs.getLong(3),
                        rs.getLong(4), rs.getLong(5))).list();
        // Work back from the same snapshot so copied members need no synthetic activity.
        var result = new ArrayList<Day>();
        long closing = baseline.members();
        for (var date = today; !date.isBefore(start); date = date.minusDays(1)) {
            LocalDate day = date;
            var counts = changes.stream().filter(c -> c.date().equals(day)).findFirst()
                    .orElse(new Counts(day, 0, 0, 0, 0));
            long opening = closing - counts.added() + counts.removed();
            result.addFirst(new Day(day, opening, counts.added(), counts.removed(), closing,
                    counts.operations(), counts.undos()));
            closing = opening;
        }
        return result;
    }

    Page read(String actor, Filter filter, boolean report) {
        String operation = filter.operation() == null ? "" : filter.operation();
        if (!List.of("", "ADD_TAGS", "REMOVE_TAGS", "ADD_MEMBERS", "REMOVE_MEMBERS",
                "MERGE_MEMBERS", "SYNC_MEMBERS").contains(operation)
                || (filter.version() != null && filter.version() < 1)
                || (filter.before() != null && (report || filter.before() < 1)))
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        int limit = report ? 1000 : 10;
        var rows = db.sql("""
                select a.entry,a.recorded_at,a.operation,a.undone,original.entry as source,
                       case when :report then null else c.name end as name,a.versions
                from risk_bulk_activity a
                left join risk_bulk_activity original on a.undone and not original.undone
                    and original.trader_id=a.trader_id and original.batch_id=a.batch_id
                left join risk_history_collection c on c.trader_id=a.trader_id and c.id=a.collection_id
                where a.trader_id=:actor and a.entry<:before
                  and (:operation='' or a.operation=:operation)
                  and a.undone=coalesce(cast(:undo as boolean),a.undone)
                  and (:version=0 or a.versions @> jsonb_build_array(cast(:version as bigint)))
                order by a.entry desc limit :size
                """).param("actor", actor).param("before", filter.before() == null ? Long.MAX_VALUE : filter.before())
                .param("operation", operation).param("undo", filter.undo()).param("report", report)
                .param("version", filter.version() == null ? 0L : filter.version()).param("size", limit + 1)
                .query((r, i) -> new Entry(r.getLong("entry"), r.getObject("recorded_at", OffsetDateTime.class).toInstant(),
                        r.getString("operation"), r.getBoolean("undone"), r.getObject("source", Long.class),
                        r.getString("name"), Arrays.asList(JSON.readValue(r.getString("versions"), Long[].class)))).list();
        if (rows.size() <= limit) return new Page(rows, null);
        if (report) throw new ResponseStatusException(HttpStatus.PAYLOAD_TOO_LARGE);
        return new Page(rows.subList(0, limit), rows.get(limit - 1).entry());
    }
}
