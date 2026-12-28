package com.projectforecast.web;

import java.security.Principal;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.server.ResponseStatusException;

@RestController
@Profile("local-web")
@RequestMapping("/api/discovery")
class DiscoveryApi {
    private final JdbcClient db;

    record PickSaved() {}
    private final ApplicationEventPublisher events;

    DiscoveryApi(JdbcClient db, ApplicationEventPublisher events) {
        this.events = events;
        this.db = db;
    }

    record Event(String id, OffsetDateTime publishedAt, OffsetDateTime cutoff, Boolean answer,
                 OffsetDateTime pickedAt, Boolean outcome, String sourceUrl, long total, long recent, long prior, long following) {}
    record Person(String name, boolean followed) {}
    record Board(OffsetDateTime now, boolean visible, List<Person> people, List<Event> events,
                 PracticePerformance performance) {}
    record Choice(Boolean value) {}

    private String actor(Principal user) {
        return db.sql("""
                select t.id from trader t join web_account w on w.trader_id=t.id
                where t.id=:id and t.eligible and w.role='TRADER' for share of t
                """).param("id", user.getName()).query(String.class).optional()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.FORBIDDEN));
    }

    private static boolean value(Choice choice) {
        if (choice.value() == null) throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        return choice.value();
    }

    @GetMapping
    @Transactional(isolation = Isolation.REPEATABLE_READ)
    public Board board(Principal user) {
        String id = actor(user);
        var now = db.sql("select now()").query(OffsetDateTime.class).single();
        boolean visible = db.sql("select visible from discovery_profile where trader_id=:id")
                .param("id", id).query(Boolean.class).optional().orElse(false);
        var people = db.sql("""
                select d.trader_id as name, f.target is not null as followed
                from discovery_profile d join trader t on t.id=d.trader_id
                left join discovery_follow f on f.target=t.id and f.follower=:id
                where t.eligible and d.visible and t.id<>:id order by t.id
                """).param("id", id).query(Person.class).list();
        var events = db.sql("""
                select e.id, e.published_at, e.cutoff,
                    bool_or(p.answer) filter (where p.trader_id=:id) as answer,
                    max(p.picked_at) filter (where p.trader_id=:id) as picked_at,
                    r.outcome, r.source_url, count(p.trader_id) as total,
                    count(*) filter (where p.picked_at > now()-interval '24 hours') as recent,
                    count(*) filter (where p.picked_at > now()-interval '48 hours'
                        and p.picked_at <= now()-interval '24 hours') as prior,
                    count(f.target) filter (where d.visible and t.eligible) as following
                from discovery_event e left join discovery_pick p on p.event_id=e.id
                left join discovery_result r on r.event_id=e.id
                    and r.reviewed_at between e.cutoff and now()
                left join discovery_follow f on f.target=p.trader_id and f.follower=:id
                left join discovery_profile d on d.trader_id=f.target
                left join trader t on t.id=f.target
                where e.published_at <= now()
                group by e.id,r.event_id order by e.published_at desc,e.id
                """).param("id", id).query(Event.class).list();
        return new Board(now, visible, people, events, PracticePerformance.read(db, id));
    }

    @PostMapping("/pick/{event}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Transactional
    public void pick(Principal user, @PathVariable String event, @RequestBody Choice choice) {
        String id = actor(user);
        int inserted = db.sql("""
                insert into discovery_pick (trader_id,event_id,answer,picked_at)
                select :id,id,:answer,statement_timestamp() from discovery_event
                where id=:event and published_at <= statement_timestamp() and cutoff > statement_timestamp()
                on conflict do nothing
                """).param("id", id).param("event", event).param("answer", value(choice)).update();
        if (inserted == 1) {
            events.publishEvent(new PickSaved());
        } else {
            boolean replay = db.sql("""
                    select exists(select 1 from discovery_pick where trader_id=:id and event_id=:event and answer=:answer)
                    """).param("id", id).param("event", event).param("answer", value(choice)).query(Boolean.class).single();
            if (!replay) throw new ResponseStatusException(HttpStatus.CONFLICT, "This question is closed or already answered.");
        }
    }

    @PostMapping("/ranking")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Transactional
    public void ranking(Principal user, @RequestBody Choice choice) {
        db.sql("""
                insert into discovery_ranking (trader_id,listed) values (:id,:listed)
                on conflict (trader_id) do update set listed=excluded.listed
                """).param("id", actor(user)).param("listed", value(choice)).update();
    }

    @PostMapping("/visibility")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Transactional
    public void visibility(Principal user, @RequestBody Choice choice) {
        String id = actor(user);
        db.sql("""
                insert into discovery_profile values (:id,:visible)
                on conflict (trader_id) do update set visible=excluded.visible
                """).param("id", id).param("visible", value(choice)).update();
        if (!choice.value()) db.sql("delete from discovery_follow where target=:id").param("id", id).update();
    }

    @PostMapping("/follow/{target}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Transactional
    public void follow(Principal user, @PathVariable String target, @RequestBody Choice choice) {
        String id = actor(user);
        if (value(choice)) {
            db.sql("""
                    select d.trader_id from discovery_profile d join trader t on t.id=d.trader_id
                    where d.trader_id=:target and d.visible and t.eligible and t.id<>:id for share of d
                    """).param("id", id).param("target", target).query(String.class).optional()
                    .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
            db.sql("insert into discovery_follow values (:id,:target) on conflict do nothing")
                    .param("id", id).param("target", target).update();
        } else {
            db.sql("delete from discovery_follow where follower=:id and target=:target")
                    .param("id", id).param("target", target).update();
        }
    }

    enum Symbol { Star, Cup, Target, Flame }
    enum Topic { Economics, Entertainment, Politics, Sports }
    record ProfileEdit(Symbol symbol, Topic topic, Boolean listed) {}
    record Participant(String name, String symbol, String topic, boolean listed, boolean mine) {}

    @GetMapping("/profiles")
    @Transactional
    public List<Participant> profiles(Principal user) {
        return db.sql("""
                select t.id as name, coalesce(c.symbol,'Star') as symbol, coalesce(c.topic,'Sports') as topic,
                       coalesce(c.listed,false) as listed, t.id=:id as mine
                from trader t join web_account w on w.trader_id=t.id
                left join discovery_card c on c.trader_id=t.id
                where t.eligible and w.role='TRADER' and (t.id=:id or c.listed)
                order by t.id
                """).param("id", actor(user)).query(Participant.class).list();
    }

    @PostMapping("/profiles")
    @Transactional
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void edit(Principal user, @RequestBody ProfileEdit edit) {
        if (edit.symbol() == null || edit.topic() == null)
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        db.sql("""
                insert into discovery_card (trader_id,symbol,topic,listed) values (:id,:symbol,:topic,coalesce(:listed,false))
                on conflict (trader_id) do update set symbol=excluded.symbol,topic=excluded.topic,
                    listed=coalesce(:listed,discovery_card.listed)
                """).param("id", actor(user)).param("symbol", edit.symbol().name())
                .param("topic", edit.topic().name()).param("listed", edit.listed()).update();
    }

    record Comment(UUID id, String body, boolean mine, String state) {}
    record Draft(String body) {}

    @GetMapping("/discussion/{event}")
    @Transactional
    public List<Comment> discussion(Principal user, @PathVariable String event) {
        return db.sql("""
                select c.id,c.body,c.author=:id as mine,c.state from discovery_thread c
                join discovery_event e on e.id=c.event_id
                join trader t on t.id=c.author join web_account w on w.trader_id=t.id
                where e.id=:event and e.published_at<=now() and t.eligible and w.role='TRADER'
                    and (c.author=:id or c.state='APPROVED')
                order by c.submitted_at,c.id
                """).param("id", actor(user)).param("event", event).query(Comment.class).list();
    }

    @PostMapping("/discussion/{event}")
    @Transactional(isolation = Isolation.READ_COMMITTED)
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void submit(Principal user, @PathVariable String event, @RequestBody Draft draft) {
        String id = actor(user);
        String body = draft.body() == null ? "" : draft.body().strip();
        if (body.isBlank() || body.length() > 400 || body.chars().anyMatch(c -> c == 0 || Character.getType(c) == Character.FORMAT))
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        // Serialize the quota check for this author, including submissions from other tabs.
        db.sql("select pg_advisory_xact_lock(330,hashtext(:id))").param("id", id)
                .query((rs, row) -> true).single();
        if (db.sql("select exists(select 1 from discovery_comment where author=:id and event_id=:event and body=:body)")
                .param("id", id).param("event", event).param("body", body).query(Boolean.class).single()) return;
        int added = db.sql("""
                insert into discovery_comment (event_id,author,body)
                select id,:id,:body from discovery_event where id=:event and published_at<=now()
                  and (select count(*) from discovery_comment where author=:id and event_id=:event)<3
                """).param("id", id).param("event", event).param("body", body).update();
        if (added == 0) throw new ResponseStatusException(HttpStatus.CONFLICT, "Question unavailable or comment limit reached.");
    }

    record Update(UUID id, String eventId, String publisher, String url, java.time.LocalDate sourceDate,
                  String headline, String summary, String insight, OffsetDateTime publishAt, boolean unread, boolean breaking) {}
    record News(List<String> following, List<Update> updates) {}

    @GetMapping("/news")
    @Transactional(isolation = Isolation.REPEATABLE_READ)
    public News news(Principal user) {
        String id = actor(user);
        var following = db.sql("select event_id from news_follow where trader_id=:id order by event_id")
                .param("id", id).query(String.class).list();
        var updates = db.sql("""
                select n.id,n.event_id,n.publisher,n.url,n.source_date,n.headline,n.summary,n.insight,n.publish_at,n.breaking,
                    f.since is not null and f.since<=n.publish_at and s.report_id is null as unread
                from news_status n join discovery_event e on e.id=n.event_id
                left join news_follow f on f.event_id=n.event_id and f.trader_id=:id
                left join news_seen s on s.report_id=n.id and s.trader_id=:id
                where n.state='LIVE' and e.published_at<=now() order by n.publish_at desc,n.id
                """).param("id", id).query(Update.class).list();
        return new News(following, updates);
    }

    @PostMapping("/news/follow/{event}")
    @Transactional
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void followNews(Principal user, @PathVariable String event, @RequestBody Choice choice) {
        String id = actor(user);
        if (value(choice)) {
            db.sql("""
                    insert into news_follow(trader_id,event_id)
                    select :id,id from discovery_event where id=:event and published_at<=now()
                    on conflict do nothing
                    """).param("id", id).param("event", event).update();
            if (!db.sql("select exists(select 1 from news_follow where trader_id=:id and event_id=:event)")
                    .param("id", id).param("event", event).query(Boolean.class).single())
                throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        } else {
            db.sql("delete from news_follow where trader_id=:id and event_id=:event")
                    .param("id", id).param("event", event).update();
        }
    }

    @PostMapping("/news/read/{report}")
    @Transactional
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void readNews(Principal user, @PathVariable UUID report) {
        db.sql("""
                insert into news_seen(trader_id,report_id)
                select :id,n.id from news_status n join discovery_event e on e.id=n.event_id
                where n.state='LIVE' and e.published_at<=now() and n.id=:report on conflict do nothing
                """).param("id", actor(user)).param("report", report).update();
    }
}
