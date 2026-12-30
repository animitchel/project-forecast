package com.projectforecast.web;

import java.security.Principal;
import java.time.OffsetDateTime;
import java.time.Instant;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.springframework.context.annotation.Profile;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
@Profile("local-web")
@RequestMapping("/api/notifications")
class NotificationApi {
    private final JdbcClient db;
    private final NotificationDelivery delivery;

    NotificationApi(JdbcClient db, NotificationDelivery delivery) {
        this.db = db;
        this.delivery = delivery;
    }

    record Settings(Integer movement, Integer reminder, Boolean email, Boolean smart, String quietStart,
                    String quietEnd, String digestAt) {
        Settings(Integer movement, Integer reminder, Boolean email) {
            this(movement, reminder, email, false, "", "", "");
        }

        NotificationSchedule schedule() {
            return new NotificationSchedule(Boolean.TRUE.equals(smart), quietStart, quietEnd, digestAt);
        }
    }
    record Subscription(String endpoint) {}
    record Change(String action, List<Long> ids) {}
    record Snooze(String marketId, Integer minutes) {}
    record Paused(String marketId, String question, OffsetDateTime until) {}
    record Channel(String state, int attempts, OffsetDateTime changed, Instant next) {}
    record Entry(String id, String marketId, String question, OffsetDateTime occurredAt,
                 String kinds, String message, boolean seen, boolean pending, String emailBatch, String pushBatch,
                 int priority, Channel email, Channel push) {}
    record Inbox(Settings settings, boolean emailAvailable, String publicKey, boolean subscribed,
                 List<Entry> entries, List<Paused> snoozes) {}

    private Channel channel(ResultSet row, boolean mail, NotificationSchedule plan, Instant now) throws SQLException {
        String key = mail ? "email_" : "push_";
        var created = row.getObject("occurred_at", OffsetDateTime.class).toInstant();
        var changed = row.getObject(key + "changed", OffsetDateTime.class);
        int attempts = row.getInt(key + "attempts");
        int left = row.getInt(key + "left");
        String state = row.getString(key + "state");
        var retry = row.getObject(mail ? "retry_at" : "push_retry_at", OffsetDateTime.class).toInstant();
        if (state.equals("Sending") && !retry.isAfter(now)) state = left == 0 ? "Unconfirmed" : "Retry";
        if (left == 0 || state.equals("Sending")) return new Channel(state, attempts, changed, null);
        var expiry = created.plusSeconds(48 * 3600);
        if (!expiry.isAfter(now)) return new Channel("Expired", attempts, changed, null);
        if (mail ? !delivery.emailAvailable() : !delivery.pushAvailable())
            return new Channel("Unavailable", attempts, changed, null);
        var pause = row.getObject("snoozed_until", OffsetDateTime.class);
        var earliest = retry.isAfter(now) ? retry : now;
        boolean paused = pause != null && pause.toInstant().isAfter(now);
        if (paused && pause.toInstant().isAfter(earliest)) earliest = pause.toInstant();
        var due = plan.due(created, earliest, mail, row.getString("kinds").contains("Closing"));
        if (paused) state = "Snoozed";
        else if (plan.quiet(now)) state = "Quiet hours";
        else if (!state.equals("Retry")) state = due.isAfter(now) ? "Scheduled" : "Queued";
        return new Channel(state, attempts, changed, due.isAfter(now) && due.isBefore(expiry) ? due : null);
    }

    private String actor(Principal user) {
        return db.sql("""
                select t.id from trader t join web_account a on a.trader_id=t.id
                where t.id=:actor and t.eligible and a.role='TRADER'
                """).param("actor", user.getName()).query(String.class).optional()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.FORBIDDEN));
    }

    record Observation(OffsetDateTime at, Integer yes, Integer no, String volume, boolean seriesStart) {}
    record Layout(List<String> panels) {}
    private static final List<String> PANELS = List.of("movers", "cutoffs", "history");

    @GetMapping("/history")
    @Transactional(readOnly = true)
    List<Observation> history(Principal user, @RequestParam String market) {
        return observations(actor(user), market).getOrDefault(market, List.of());
    }

    @GetMapping("/report")
    @Transactional(readOnly = true)
    Map<String, List<Observation>> report(Principal user) {
        return observations(actor(user), null);
    }

    private Map<String, List<Observation>> observations(String actor, String market) {
        return db.sql("""
                select w.market_id, o.observed_at, o.yes_ask, o.no_ask, o.volume, o.series_start
                from watched_market w join market m on m.id=w.market_id
                left join watch_observation o on o.trader_id=w.trader_id and o.market_id=w.market_id
                where w.trader_id=:actor and w.saved and m.publication_state='OPEN' and not m.pilot_only
                    and (cast(:market as text) is null or w.market_id=:market)
                order by w.market_id, o.id
                """).param("actor", actor).param("market", market).query((ResultSet rows) -> {
                    Map<String, List<Observation>> result = new LinkedHashMap<>();
                    while (rows.next()) {
                        var samples = result.computeIfAbsent(rows.getString("market_id"), key -> new ArrayList<>());
                        var at = rows.getObject("observed_at", OffsetDateTime.class);
                        if (at != null) samples.add(new Observation(at, rows.getObject("yes_ask", Integer.class),
                                rows.getObject("no_ask", Integer.class), rows.getString("volume"),
                                rows.getBoolean("series_start")));
                    }
                    return result;
                });
    }

    @GetMapping("/layout")
    Layout layout(Principal user) {
        return db.sql("select panels from watch_dashboard where trader_id=:actor")
                .param("actor", actor(user)).query(String.class).optional()
                .map(value -> new Layout(List.of(value.split(",")))).orElse(new Layout(PANELS));
    }

    @PostMapping("/layout")
    @Transactional
    Layout saveLayout(Principal user, @RequestBody Layout layout) {
        var panels = layout.panels();
        if (panels == null || panels.isEmpty() || panels.size() > PANELS.size()
                || panels.stream().anyMatch(panel -> panel == null || !PANELS.contains(panel))
                || panels.stream().distinct().count() != panels.size()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Choose distinct dashboard panels");
        }
        db.sql("""
                insert into watch_dashboard(trader_id,panels) values (:actor,:panels)
                on conflict (trader_id) do update set panels=excluded.panels
                """).param("actor", actor(user)).param("panels", String.join(",", panels)).update();
        return layout;
    }

    @GetMapping
    @Transactional(readOnly = true)
    public Inbox inbox(Principal user) {
        String actor = actor(user);
        var settings = db.sql("select movement, reminder, email, smart, quiet_start, quiet_end, digest_at from notification_settings where trader_id=:actor")
                .param("actor", actor).query(Settings.class).optional().orElse(new Settings(1, 60, false));
        boolean subscribed = db.sql("select exists(select 1 from notification_settings where trader_id=:actor and push_endpoint is not null)")
                .param("actor", actor).query(Boolean.class).single();
        Instant now = Instant.now();
        var entries = db.sql("""
                select n.*,m.question,w.snoozed_until
                from market_notification n join market m on m.id=n.market_id
                join watched_market w using (trader_id,market_id)
                where n.trader_id=:actor and w.saved and m.publication_state='OPEN' and not m.pilot_only
                order by n.seen,n.priority desc,n.id desc limit 30
                """).param("actor", actor).query((row, index) -> {
                    var mail = channel(row, true, settings.schedule(), now);
                    var push = channel(row, false, settings.schedule(), now);
                    boolean pending = (row.getInt("email_left") > 0 && !mail.state().equals("Expired"))
                            || (row.getInt("push_left") > 0 && !push.state().equals("Expired"))
                            || mail.state().equals("Sending") || push.state().equals("Sending");
                    return new Entry(row.getString("id"), row.getString("market_id"), row.getString("question"),
                            row.getObject("occurred_at", OffsetDateTime.class), row.getString("kinds"),
                            row.getString("message"), row.getBoolean("seen"), pending,
                            row.getString("email_batch"), row.getString("push_batch"), row.getInt("priority"), mail, push);
                }).list();
        var snoozes = db.sql("""
                select w.market_id,m.question,w.snoozed_until as until
                from watched_market w join market m on w.market_id=m.id
                where w.trader_id=:actor and w.saved and m.publication_state='OPEN' and not m.pilot_only
                    and w.snoozed_until>now() order by w.snoozed_until,w.market_id
                """).param("actor", actor).query(Paused.class).list();
        return new Inbox(settings, delivery.emailAvailable(), delivery.publicKey(), subscribed, entries, snoozes);
    }

    @PostMapping("/snooze")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Transactional
    public void snooze(Principal user, @RequestBody Snooze request) {
        String actor = actor(user);
        if (request.marketId() == null || request.minutes() == null || !List.of(0,15,60,1440).contains(request.minutes()))
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        int changed = db.sql("""
                update watched_market w set snoozed_until=case when :minutes>0 then now()+:minutes*interval '1 minute' end
                from market m where w.trader_id=:actor and w.saved and w.market_id=:market and m.id=w.market_id
                    and m.publication_state='OPEN' and not m.pilot_only
                """).param("actor", actor).param("market", request.marketId()).param("minutes", request.minutes()).update();
        if (changed != 1) throw new ResponseStatusException(HttpStatus.NOT_FOUND);
    }

    @PostMapping("/settings")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Transactional
    public void settings(Principal user, @RequestBody Settings settings) {
        String actor = actor(user);
        boolean legacy = settings.smart() == null && settings.quietStart() == null
                && settings.quietEnd() == null && settings.digestAt() == null;
        if ((!legacy && (settings.smart() == null || !settings.schedule().valid()))
                || settings.movement() == null || !List.of(0,1,3,5,10).contains(settings.movement())
                || settings.reminder() == null || !List.of(0,15,60,1440).contains(settings.reminder())
                || settings.email() == null || (settings.email() && !delivery.emailAvailable())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        }
        db.sql("""
                insert into notification_settings(trader_id,movement,reminder,email,smart,quiet_start,quiet_end,digest_at)
                values (:actor,:movement,:reminder,:email,coalesce(:smart,false),coalesce(:start,''),coalesce(:end,''),coalesce(:digest,''))
                on conflict (trader_id) do update set movement=excluded.movement, reminder=excluded.reminder, email=excluded.email,
                    smart=coalesce(:smart,notification_settings.smart), quiet_start=coalesce(:start,notification_settings.quiet_start),
                    quiet_end=coalesce(:end,notification_settings.quiet_end), digest_at=coalesce(:digest,notification_settings.digest_at)
                """).param("actor", actor).param("movement", settings.movement())
                .param("reminder", settings.reminder()).param("email", settings.email())
                .param("smart", settings.smart()).param("start", settings.quietStart())
                .param("end", settings.quietEnd()).param("digest", settings.digestAt()).update();
        if (!settings.email()) db.sql("update market_notification set email_left=0,email_state='Cancelled',email_changed=now() where trader_id=:actor and (email_left>0 or email_state='Sending')")
                .param("actor", actor).update();
    }

    @PostMapping("/device")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Transactional
    public void device(Principal user, @RequestBody Subscription subscription) {
        String actor = actor(user);
        String endpoint = subscription.endpoint();
        if (endpoint == null || (!endpoint.isEmpty() && !delivery.accepts(endpoint))) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        }
        try {
            db.sql("""
                    insert into notification_settings(trader_id,movement,reminder,email,push_endpoint)
                    values (:actor,1,60,false,nullif(:endpoint,''))
                    on conflict (trader_id) do update set push_endpoint=excluded.push_endpoint
                    """).param("actor", actor).param("endpoint", endpoint).update();
        } catch (DuplicateKeyException conflict) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Device already registered");
        }
        db.sql("update market_notification set push_left=0,push_state='Cancelled',push_changed=now() where trader_id=:actor and (push_left>0 or push_state='Sending')")
                .param("actor", actor).update();
    }

    @PostMapping("/actions")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Transactional
    public void change(Principal user, @RequestBody Change change) {
        String actor = actor(user);
        if (change.ids() == null || change.ids().isEmpty() || change.ids().size() > 30 ||
                change.ids().stream().anyMatch(id -> id == null || id <= 0) || change.action() == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        }
        String sql = switch (change.action()) {
            case "read" -> "update market_notification set seen=true";
            case "unread" -> "update market_notification set seen=false";
            case "dismiss" -> "delete from market_notification";
            default -> throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        };
        db.sql(sql + " where trader_id=:actor and id in (:ids)")
                .param("actor", actor).param("ids", change.ids()).update();
    }
}
