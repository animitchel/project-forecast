package com.projectforecast.web;

import java.security.Principal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
@Profile("local-web")
@RequestMapping("/api/staff/news")
class NewsReview {
    private final JdbcClient db;
    private final NewsImport intake;

    private final NewsProvider provider;

    NewsReview(JdbcClient db, NewsImport intake, NewsProvider provider) {
        this.provider = provider;
        this.db = db;
        this.intake = intake;
    }

    record Story(UUID id, String eventId, String publisher, String url, LocalDate sourceDate,
                 String headline, String summary, String state, String insight, OffsetDateTime publishAt, String reviewer,
                 String origin, String matchReason, String suggestedEvent, OffsetDateTime receivedAt,
                 OffsetDateTime decidedAt, OffsetDateTime sourceTime, boolean breaking) {}
    record Queue(NewsImport.Health health, NewsProvider.Health provider, OffsetDateTime now, List<Story> stories) {}
    enum Action { APPROVE, DECLINE, WITHDRAW }
    record Decision(Action action, String insight, OffsetDateTime publishAt, String eventId, Boolean breaking) {}

    @GetMapping
    public Queue queue() {
        return new Queue(intake.health(), provider.health(), db.sql("select now()").query(OffsetDateTime.class).single(),
                db.sql("""
                select id,event_id,publisher,url,source_date,headline,summary,state,insight,publish_at,reviewer,
                       origin,match_reason,suggested_event,received_at,decided_at,source_time,breaking
                from news_status order by (state='PENDING') desc,received_at desc,id
                """).query(Story.class).list());
    }

    @PostMapping("/scan")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void scan() { intake.scan(); }

    @PostMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void decide(Principal actor, @PathVariable UUID id, @RequestBody Decision input) {
        boolean approve = input.action() == Action.APPROVE;
        boolean withdraw = input.action() == Action.WITHDRAW;
        boolean urgent = Boolean.TRUE.equals(input.breaking());
        if ((!approve && (urgent || input.eventId() != null)) || input.action() == null || (approve && !NewsImport.text(input.insight(), 600))
                || (!approve && (input.insight() != null || input.publishAt() != null)))
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        int added = db.sql("""
                insert into news_decision(report_id,step,action,reviewer,publish_at,insight,assigned_event,urgent)
                select id,:step,:action,:actor,
                    case when :approve then coalesce(cast(:at as timestamptz),statement_timestamp()) end,:insight,
                    case when :approve then coalesce(:event,event_id) end,:urgent
                from news_status where id=:id
                  and ((:withdraw and state in ('SCHEDULED','LIVE')) or (not :withdraw and state='PENDING'))
                  and coalesce(cast(:at as timestamptz),statement_timestamp())>=statement_timestamp()
                  and (not :approve or exists(select 1 from discovery_event e
                      where e.id=coalesce(:event,news_status.event_id) and e.published_at<=now()))
                  and (not :urgent or coalesce(cast(:at as timestamptz),statement_timestamp())
                      < source_time+interval '24 hours')
                on conflict do nothing
                """).param("id", id).param("step", withdraw ? 2 : 1).param("action", input.action().name())
                .param("actor", actor.getName()).param("approve", approve).param("withdraw", withdraw)
                .param("event", input.eventId()).param("urgent", urgent)
                .param("at", input.publishAt()).param("insight", input.insight()).update();
        if (added != 1) throw new ResponseStatusException(HttpStatus.CONFLICT, "Check the question, schedule, breaking window and review state.");
    }
}
