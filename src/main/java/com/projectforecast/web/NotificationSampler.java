package com.projectforecast.web;

import java.time.Clock;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Objects;

import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Profile("local-web")
class NotificationSampler {
    private final JdbcClient db;
    private final Clock clock;
    private final NotificationDelivery delivery;

    NotificationSampler(JdbcClient db, Clock clock, NotificationDelivery delivery) {
        this.db = db;
        this.clock = clock;
        this.delivery = delivery;
    }

    record Sample(String actor, String id, OffsetDateTime closesAt, String status, long volume,
                  Integer yesAsk, Integer noAsk, Integer previousYes, Integer previousNo, Long previousVolume,
                  Boolean previousOpen, OffsetDateTime remindedFor, OffsetDateTime sampledAt, OffsetDateTime recordedAt,
                  int movement, int reminder, String outcomeFilter, String directionFilter,
                  String targetOutcome, String targetDirection, Integer targetPrice, boolean targetReady,
                  boolean muted, boolean trades, boolean email, boolean push) {}

    @Scheduled(fixedDelayString = "PT4S", initialDelayString = "${forecast.notification-start:PT4S}")
    @Transactional
    public void sample() {
        var now = OffsetDateTime.now(clock);
        var rows = db.sql("""
                select w.trader_id as actor, m.id, m.closes_at, m.status, m.volume, m.yes_ask, m.no_ask,
                    w.previous_yes, w.previous_no, w.previous_volume, w.previous_open, w.reminded_for, w.sampled_at, w.recorded_at,
                    coalesce(nullif(w.movement,-1),s.movement,1) as movement,
                    coalesce(nullif(w.reminder,-1),s.reminder,60) as reminder,
                    w.outcome_filter, w.direction_filter, w.target_outcome, w.target_direction,
                    w.target_price, w.target_ready, w.muted, coalesce(p.trade_updates,true) as trades,
                    coalesce(s.email,false) as email, s.push_endpoint is not null as push
                from watched_market w join (
                """ + ExchangeReadModel.MARKETS + """
                ) m on m.id=w.market_id
                join trader t on t.id=w.trader_id and t.eligible
                join web_account a on a.trader_id=t.id and a.role='TRADER'
                left join trader_preferences p on p.trader_id=t.id
                left join notification_settings s on s.trader_id=t.id
                where w.saved order by w.trader_id,w.market_id for update of w skip locked
                """).param("now", now).param("pilot", false).query(Sample.class).list();
        var changed = new HashSet<String>();
        for (var row : rows) {
            if (recordSample(row, now)) changed.add(row.actor());
        }
        for (String actor : changed) {
            db.sql("""
                    delete from market_notification where id in (
                        select id from market_notification where trader_id=:actor order by id desc offset 30)
                    """).param("actor", actor).update();
        }
    }

    private boolean recordSample(Sample r, OffsetDateTime now) {
        boolean open = r.status().equals("OPEN");
        boolean recent = r.sampledAt() != null && !r.sampledAt().isBefore(now.minusSeconds(15))
                && !r.sampledAt().isAfter(now);
        boolean start = !recent || !Boolean.TRUE.equals(r.previousOpen()) || r.recordedAt() == null;
        boolean record = open && (start || !r.recordedAt().isAfter(now.minusMinutes(15))
                || !Objects.equals(r.yesAsk(), r.previousYes()) || !Objects.equals(r.noAsk(), r.previousNo())
                || !Objects.equals(r.previousVolume(), r.volume()));
        if (record) recordObservation(r, now, start);
        boolean remind = open && r.reminder() > 0 && !r.closesAt().isAfter(now.plusMinutes(r.reminder()))
                && (r.remindedFor() == null || !r.closesAt().isEqual(r.remindedFor())) && !r.muted();
        var kinds = new ArrayList<String>();
        var messages = new ArrayList<String>();
        int largest = 0;
        if (open && recent && Boolean.TRUE.equals(r.previousOpen())) {
            largest = price(messages, r, "YES", r.previousYes(), r.yesAsk());
            largest = Math.max(largest, price(messages, r, "NO", r.previousNo(), r.noAsk()));
            if (!messages.isEmpty()) kinds.add("Prices");
            if (r.targetReady()) {
                boolean yes = "YES".equals(r.targetOutcome());
                Integer from = yes ? r.previousYes() : r.previousNo();
                Integer to = yes ? r.yesAsk() : r.noAsk();
                boolean rise = "Rise".equals(r.targetDirection());
                if (crosses(from, to, r.targetPrice(), rise)) {
                    kinds.add("Targets");
                    String move = r.targetOutcome() + " ask " + from + " → " + to;
                    messages.remove(move);
                    messages.add(move + " (target " + (rise ? "≥ " : "≤ ") + r.targetPrice() + " credits)");
                }
            }
        }
        if (remind) {
            kinds.add("Closing");
            messages.add("Closes soon · " + r.closesAt().withOffsetSameInstant(ZoneOffset.UTC)
                    .format(DateTimeFormatter.ofPattern("dd MMM uuuu HH:mm 'UTC'", Locale.UK)));
        } else if (!open && r.reminder() > 0 && Boolean.TRUE.equals(r.previousOpen())) {
            kinds.add("Closing");
            messages.add("Market closed");
        }
        if (r.trades() && r.previousVolume() != null && r.volume() > r.previousVolume()) {
            kinds.add("Trades");
            long count = r.volume() - r.previousVolume();
            messages.add(count + (count == 1 ? " share traded" : " shares traded"));
        }
        db.sql("""
                update watched_market set sampled_at=:now, previous_yes=:yes, previous_no=:no,
                    previous_volume=:volume, previous_open=:open, target_ready=target_price is not null,
                    recorded_at=case when :record then :now else recorded_at end,
                    reminded_for=case when :remind then :cutoff else reminded_for end
                where trader_id=:actor and market_id=:id
                """).param("now", now).param("record", record).param("yes", r.yesAsk()).param("no", r.noAsk())
                .param("volume", r.volume()).param("open", open).param("remind", remind)
                .param("cutoff", r.closesAt()).param("actor", r.actor()).param("id", r.id()).update();
        if (r.muted() || messages.isEmpty()) return false;
        db.sql("""
                insert into market_notification(trader_id,market_id,kinds,message,email_left,push_left,priority,email_state,push_state)
                values (:actor,:id,:kinds,:message,:email,:push,:priority,
                    case when :email>0 then 'Queued' else 'Off' end,case when :push>0 then 'Queued' else 'Off' end)
                """).param("actor", r.actor()).param("id", r.id()).param("kinds", String.join(",", kinds))
                .param("priority", priority(kinds, largest, r.movement()))
                .param("message", String.join(" · ", messages))
                .param("email", r.email() && delivery.emailAvailable() ? 3 : 0)
                .param("push", r.push() && delivery.pushAvailable() ? 3 : 0).update();
        return true;
    }

    private void recordObservation(Sample row, OffsetDateTime now, boolean start) {
        db.sql("""
                insert into watch_observation(trader_id,market_id,observed_at,yes_ask,no_ask,volume,series_start)
                values (:actor,:id,:now,:yes,:no,:volume,:start)
                """).param("actor", row.actor()).param("id", row.id()).param("now", now)
                .param("yes", row.yesAsk()).param("no", row.noAsk())
                .param("volume", row.volume()).param("start", start).update();
        db.sql("""
                delete from watch_observation where id in (
                    select id from watch_observation where trader_id=:actor and market_id=:id
                    order by id desc offset 120)
                """).param("actor", row.actor()).param("id", row.id()).update();
    }

    static boolean crosses(Integer from, Integer to, int target, boolean rise) {
        if (from == null || to == null) return false;
        return rise ? from < target && to >= target : from > target && to <= target;
    }

    static int priority(List<String> kinds, int largest, int threshold) {
        if (kinds.contains("Closing")) return 3;
        if (kinds.contains("Targets") || largest >= Math.max(5, 2 * threshold)) return 2;
        return kinds.size() > 1 ? 1 : 0;
    }

    static int price(List<String> messages, Sample r, String outcome, Integer from, Integer to) {
        if (r.movement() == 0 || Objects.equals(from, to)
                || !(r.outcomeFilter().equals("Both") || r.outcomeFilter().equals(outcome))) return 0;
        if (from == null || to == null) {
            if (r.movement() != 1 || !r.directionFilter().equals("Either")) return 0;
        } else if (Math.abs(to - from) < r.movement() || (r.directionFilter().equals("Rise") && to < from)
                || (r.directionFilter().equals("Fall") && to > from)) return 0;
        messages.add(outcome + " ask " + Objects.toString(from, "—") + " → " + Objects.toString(to, "—"));
        return from == null || to == null ? 0 : Math.abs(to - from);
    }
}
