package com.projectforecast.web;

import java.security.Principal;
import java.time.OffsetDateTime;
import java.util.List;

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
                 OffsetDateTime pickedAt, long total, long recent, long prior, long following) {}
    record Person(String name, boolean followed) {}
    record Board(OffsetDateTime now, boolean visible, List<Person> people, List<Event> events) {}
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
                    count(p.trader_id) as total,
                    count(*) filter (where p.picked_at > now()-interval '24 hours') as recent,
                    count(*) filter (where p.picked_at > now()-interval '48 hours'
                        and p.picked_at <= now()-interval '24 hours') as prior,
                    count(f.target) filter (where d.visible and t.eligible) as following
                from discovery_event e left join discovery_pick p on p.event_id=e.id
                left join discovery_follow f on f.target=p.trader_id and f.follower=:id
                left join discovery_profile d on d.trader_id=f.target
                left join trader t on t.id=f.target
                where e.published_at <= now()
                group by e.id order by e.published_at desc,e.id
                """).param("id", id).query(Event.class).list();
        return new Board(now, visible, people, events);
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
}
