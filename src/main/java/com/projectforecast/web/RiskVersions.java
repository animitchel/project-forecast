package com.projectforecast.web;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.OffsetDateTime;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.UUID;

import com.projectforecast.web.PortfolioRiskApi.Limits;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.json.JsonMapper;

@Service
@Profile("local-web")
class RiskVersions {
    private static final JsonMapper JSON = new JsonMapper();
    private static final int PAGE_SIZE = 10;
    private final JdbcClient db;
    private final Clock clock;

    RiskVersions(JdbcClient db, Clock clock) {
        this.db = db;
        this.clock = clock;
    }

    record Source(long version, String side) {}
    record Change(UUID id, long version, Instant recordedAt, String action, UUID profileId, String profileName,
                  Limits before, Limits after, Long sourceVersion, String sourceSide, Annotation annotation) {}
    record Page(long head, List<Change> changes, Long nextBefore) {}

    long head(String actor) {
        return db.sql("select coalesce(max(version),0) from risk_settings_change where trader_id=:actor")
                .param("actor", actor).query(Long.class).single();
    }

    // All writers hold the same exposure_limits row lock until commit.
    void append(String actor, String action, UUID profileId, String name, Limits before, Limits after, Source source) {
        if (Objects.equals(before, after)) return;
        db.sql("""
                insert into risk_settings_change(id,trader_id,version,recorded_at,action,profile_id,profile_name,
                                                 previous_settings,resulting_settings,source_version,source_side)
                values (:id,:actor,:version,:now,:action,:profile,:name,cast(:old as jsonb),cast(:new as jsonb),:source,:side)
                """).param("id", UUID.randomUUID()).param("actor", actor).param("version", head(actor) + 1)
                .param("now", OffsetDateTime.now(clock)).param("action", source == null ? action : "ROLLBACK")
                .param("profile", profileId).param("name", name)
                .param("old", before == null ? null : JSON.writeValueAsString(before))
                .param("new", after == null ? null : JSON.writeValueAsString(after))
                .param("source", source == null ? null : source.version())
                .param("side", source == null ? null : source.side()).update();
    }

    record Annotation(Long revision, Boolean bookmarked, String note, String tags) {}
    record Search(String text, String target, String action, LocalDate from, LocalDate to, Long before,
                  Boolean bookmarked, Boolean hasNote, String tags, Boolean matchAll, UUID collection) {
        Search(String text, String target, String action, LocalDate from, LocalDate to, Long before) {
            this(text, target, action, from, to, before, null, null, null, null, null);
        }
    }

    private static final String HISTORY = """
            select c.*, a.revision, a.bookmarked, a.note, a.tags
            from risk_settings_change c left join risk_version_annotation a using (trader_id, version)
            where trader_id=:actor
            """;

    static String tags(String raw) {
        if (raw == null) return "";
        if (raw.length() > 512 || raw.codePoints().anyMatch(Character::isISOControl)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid tags");
        }
        var items = Arrays.stream(raw.split(",")).map(String::strip).filter(t -> !t.isEmpty())
                .map(t -> t.toLowerCase(Locale.ROOT)).distinct().toList();
        if (items.size() > 8 || items.stream().anyMatch(t -> t.length() > 32)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid tags");
        }
        return String.join(",", items);
    }

    void lockLibrary(String actor) {
        db.sql("select pg_advisory_xact_lock(hashtextextended(:actor, 427))")
                .param("actor", actor).query((rs, i) -> true).single();
    }

    void annotate(String actor, UUID id, Annotation input) {
        if (input.revision() == null || input.revision() < 0 || input.bookmarked() == null
                || input.note() == null || input.tags() == null || input.note().length() > 1000
                || input.note().codePoints().anyMatch(c -> Character.isISOControl(c) && c != 10 && c != 13)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid annotation");
        }
        var version = find(actor, id).version();
        boolean create = input.revision() == 0;
        var query = db.sql(create ? """
                insert into risk_version_annotation(trader_id,version,revision,bookmarked,note,tags)
                values (:actor,:version,1,:bookmark,:note,:tags) on conflict do nothing
                """ : """
                update risk_version_annotation set revision=revision+1, bookmarked=:bookmark, note=:note, tags=:tags
                where trader_id=:actor and version=:version and revision=:revision
                """).param("actor", actor).param("version", version).param("bookmark", input.bookmarked())
                .param("note", input.note().strip()).param("tags", tags(input.tags()));
        if (!create) query.param("revision", input.revision());
        if (query.update() != 1) throw new ResponseStatusException(HttpStatus.CONFLICT, "Annotation changed");
    }

    Page page(String actor, long before) {
        return search(actor, new Search("", "", "", null, null, before));
    }

    Page search(String actor, Search filter) {
        return search(actor, filter, PAGE_SIZE);
    }

    Page search(String actor, Search filter, int size) {
        String text = filter.text() == null ? "" : filter.text().strip();
        String target = filter.target() == null ? "" : filter.target();
        String action = filter.action() == null ? "" : filter.action();
        if (text.length() > 120 || text.codePoints().anyMatch(Character::isISOControl)
                || !List.of("", "live", "profile").contains(target)
                || !List.of("", "DEFAULTS", "RULE", "REMOVE_RULE", "BATCH", "CREATE", "UPDATE", "DELETE", "ROLLBACK").contains(action)
                || (filter.before() != null && filter.before() < 1)
                || (filter.from() != null && (filter.from().getYear() < 1 || filter.from().getYear() > 9999))
                || (filter.to() != null && (filter.to().getYear() < 1 || filter.to().getYear() > 9999))
                || (filter.from() != null && filter.to() != null && filter.from().isAfter(filter.to()))) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid history filters");
        }
        var zone = ZoneId.of("Africa/Lagos");
        String selected = tags(filter.tags());
        StringBuilder sql = new StringBuilder(HISTORY).append(" and version<:before");
        if (filter.collection() != null) sql.append("""
                 and exists (select 1 from risk_history_member m where m.trader_id=c.trader_id
                     and m.version=c.version and m.collection_id=:collection)
                """);
        if (filter.bookmarked() != null) sql.append(" and coalesce(bookmarked,false)=:bookmark");
        if (filter.hasNote() != null) sql.append(" and (coalesce(note,'')<>'')=:hasNote");
        if (!selected.isEmpty()) sql.append(" and string_to_array(tags,',')")
                .append(Boolean.TRUE.equals(filter.matchAll()) ? " @> " : " && ").append("string_to_array(:tags,',')");
        if (!target.isEmpty()) sql.append(target.equals("live") ? " and profile_id is null" : " and profile_id is not null");
        if (!action.isEmpty()) sql.append(" and action=:action");
        if (filter.from() != null) sql.append(" and recorded_at>=:start");
        if (filter.to() != null) sql.append(" and recorded_at<:end");
        if (!text.isEmpty()) sql.append("""
                 and (version::text=:text or strpos(lower(profile_name), lower(:text))>0 or
                    strpos(lower(note),lower(:text))>0 or strpos(lower(tags),lower(:text))>0 or exists (
                    select 1 from jsonb_array_elements(
                        coalesce(previous_settings->'rules','[]'::jsonb) || coalesce(resulting_settings->'rules','[]'::jsonb)
                    ) r where strpos(lower(r->>'label'),lower(:text))>0))
                """);
        var query = db.sql(sql.append(" order by version desc limit :size").toString())
                .param("actor", actor).param("before", filter.before() == null ? Long.MAX_VALUE : filter.before())
                .param("size", size + 1);
        if (filter.collection() != null) query.param("collection", filter.collection());
        if (filter.bookmarked() != null) query.param("bookmark", filter.bookmarked());
        if (filter.hasNote() != null) query.param("hasNote", filter.hasNote());
        if (!selected.isEmpty()) query.param("tags", selected);
        if (!action.isEmpty()) query.param("action", action);
        if (filter.from() != null) query.param("start", filter.from().atStartOfDay(zone).toOffsetDateTime());
        if (filter.to() != null) query.param("end", filter.to().plusDays(1).atStartOfDay(zone).toOffsetDateTime());
        if (!text.isEmpty()) query.param("text", text);
        var items = query.query(this::read).list();
        boolean more = items.size() > size;
        var page = more ? items.subList(0, size) : items;
        return new Page(head(actor), page, more ? page.getLast().version() : null);
    }

    Change find(String actor, UUID id) {
        return db.sql(HISTORY + " and id=:id")
                .param("actor", actor).param("id", id).query(this::read).optional()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
    }

    private Change read(ResultSet row, int index) throws SQLException {
        var before = row.getString("previous_settings");
        var after = row.getString("resulting_settings");
        return new Change(row.getObject("id", UUID.class), row.getLong("version"),
                row.getObject("recorded_at", OffsetDateTime.class).toInstant(), row.getString("action"),
                row.getObject("profile_id", UUID.class), row.getString("profile_name"),
                before == null ? null : JSON.readValue(before, Limits.class),
                after == null ? null : JSON.readValue(after, Limits.class),
                row.getObject("source_version", Long.class), row.getString("source_side"),
                new Annotation(row.getLong("revision"), row.getBoolean("bookmarked"),
                        Objects.toString(row.getString("note"), ""), Objects.toString(row.getString("tags"), "")));
    }
}
