package com.projectforecast.web;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.stream.Collectors;

import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Profile("local-web")
class NotificationQueue {
    private final JdbcClient db;
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("dd MMM HH:mm 'WAT'", Locale.UK)
            .withZone(NotificationSchedule.LAGOS);

    NotificationQueue(JdbcClient db) { this.db = db; }

    record Pending(long id, String actor, String question, String message, String kinds, OffsetDateTime occurredAt,
                   OffsetDateTime retryAt, OffsetDateTime pushRetryAt, boolean email, String endpoint,
                   boolean smart, String quietStart, String quietEnd, String digestAt, int priority) {
        NotificationSchedule schedule() { return new NotificationSchedule(smart, quietStart, quietEnd, digestAt); }

        boolean due(boolean mail, Instant now) {
            if ((mail && !email) || (!mail && endpoint == null)) return false;
            var plan = schedule();
            var retry = mail ? retryAt : pushRetryAt;
            return !plan.quiet(now) && !plan.due(occurredAt.toInstant(), retry.toInstant(), mail,
                    kinds.contains("Closing")).isAfter(now);
        }
    }

    record Batch(String actor, boolean email, String endpoint, boolean digest, List<Pending> rows) {
        List<Long> ids() { return rows.stream().map(Pending::id).toList(); }

        String content() {
            return rows.stream()
                    .sorted(Comparator.comparingInt(Pending::priority).reversed()
                            .thenComparing(Pending::occurredAt, Comparator.reverseOrder()))
                    .map(r -> TIME.format(r.occurredAt()) + " · " + r.question() + "\n" + r.message())
                    .collect(Collectors.joining("\n\n"));
        }
    }

    // Lock settings and pending rows only for selection and lease, never during transport I/O.
    @Transactional
    public Batch claim(Instant now, boolean mail, boolean push) {
        var timestamp = now.atOffset(ZoneOffset.UTC);
        var candidates = db.sql("""
                select n.id,n.trader_id as actor,m.question,n.message,n.kinds,n.occurred_at,n.retry_at,n.push_retry_at,
                    n.email_left>0 and s.email and :mail as email,
                    case when n.push_left>0 and :push then s.push_endpoint end as endpoint,
                    s.smart,s.quiet_start,s.quiet_end,s.digest_at,n.priority
                from market_notification n join notification_settings s on s.trader_id=n.trader_id
                join trader t on t.id=n.trader_id and t.eligible
                join web_account a on a.trader_id=t.id and a.role='TRADER'
                join watched_market w on w.trader_id=n.trader_id and w.market_id=n.market_id
                join market m on m.id=w.market_id and not m.pilot_only and m.publication_state='OPEN'
                where w.saved and not w.muted and n.occurred_at>=:oldest
                    and (w.snoozed_until is null or w.snoozed_until<=:now)
                  and ((:mail and n.email_left>0 and s.email and n.retry_at<=:now)
                    or (:push and n.push_left>0 and s.push_endpoint is not null and n.push_retry_at<=:now))
                order by n.priority desc,n.id for update of s,n skip locked
                """).param("mail", mail).param("push", push).param("now", timestamp)
                .param("oldest", timestamp.minusHours(48)).query(Pending.class).list();
        for (var first : candidates) {
            boolean email = first.due(true, now);
            if (!email && !first.due(false, now)) continue;
            boolean digest = email && !first.digestAt().isEmpty();
            var rows = new ArrayList<Pending>();
            rows.add(first);
            if (digest || first.smart() || !first.quietStart().isEmpty()) {
                for (var row : candidates) {
                    if (row.id() != first.id() && row.actor().equals(first.actor()) && row.due(email, now)) rows.add(row);
                }
            }
            var batch = new Batch(first.actor(), email, email ? null : first.endpoint(), digest, List.copyOf(rows));
            db.sql(email ? """
                    update market_notification set retry_at=:retry,email_left=email_left-1,
                        email_state='Sending',email_changed=:now,email_attempts=email_attempts+1 where id in (:ids)
                    """ : """
                    update market_notification set push_retry_at=:retry,push_left=push_left-1,
                        push_state='Sending',push_changed=:now,push_attempts=push_attempts+1 where id in (:ids)
                    """).param("now", timestamp)
                    .param("retry", timestamp.plusMinutes(1)).param("ids", batch.ids()).update();
            return batch;
        }
        return null;
    }

    boolean stillEligible(Batch batch, Instant now) {
        var schedule = batch.rows().getFirst().schedule();
        if (schedule.quiet(now)) return false;
        return db.sql("""
                select count(*) from market_notification n
                join notification_settings s on s.trader_id=n.trader_id
                join watched_market w on w.trader_id=n.trader_id and w.market_id=n.market_id
                join trader t on t.id=n.trader_id and t.eligible
                join web_account a on a.trader_id=t.id and a.role='TRADER'
                join market m on m.id=w.market_id and not m.pilot_only and m.publication_state='OPEN'
                where n.id in (:ids) and n.trader_id=:actor and w.saved and not w.muted
                    and (w.snoozed_until is null or w.snoozed_until<=:now)
                    and s.smart=:smart and s.quiet_start=:start and s.quiet_end=:end and s.digest_at=:digest
                    and ((:mail and s.email) or (not :mail and s.push_endpoint=:endpoint))
                """).param("ids", batch.ids()).param("actor", batch.actor()).param("smart", schedule.smart()).param("now", now.atOffset(ZoneOffset.UTC))
                .param("start", schedule.quietStart()).param("end", schedule.quietEnd()).param("digest", schedule.digestAt())
                .param("mail", batch.email()).param("endpoint", batch.endpoint())
                .query(Integer.class).single() == batch.rows().size();
    }

    // A preference change between lease and dispatch must not consume an attempt.
    void defer(Batch batch) {
        db.sql(batch.email() ? """
                update market_notification set email_changed=now(),email_state='Queued',
                    retry_at=now(),email_left=email_left+1,email_attempts=email_attempts-1
                where id in (:ids) and trader_id=:actor and email_state='Sending'
                """ : """
                update market_notification set push_changed=now(),push_state='Queued',
                    push_retry_at=now(),push_left=push_left+1,push_attempts=push_attempts-1
                where id in (:ids) and trader_id=:actor and push_state='Sending'
                """).param("ids", batch.ids()).param("actor", batch.actor()).update();
    }

    void failed(Batch batch) {
        db.sql(batch.email() ? """
                update market_notification set email_changed=now(),
                    email_state=case when email_left>0 then 'Retry' else 'Failed' end
                where id in (:ids) and trader_id=:actor and email_state='Sending'
                """ : """
                update market_notification set push_changed=now(),
                    push_state=case when push_left>0 then 'Retry' else 'Failed' end
                where id in (:ids) and trader_id=:actor and push_state='Sending'
                """).param("ids", batch.ids()).param("actor", batch.actor()).update();
    }

    void accepted(Batch batch) {
        db.sql(batch.email()
                ? "update market_notification set email_left=0,email_batch=:batch,email_changed=now(),email_state='Accepted' where id in (:ids) and trader_id=:actor"
                : "update market_notification set push_left=0,push_batch=:batch,push_changed=now(),push_state='Accepted' where id in (:ids) and trader_id=:actor")
                .param("ids", batch.ids()).param("actor", batch.actor()).param("batch", UUID.randomUUID()).update();
    }
}
