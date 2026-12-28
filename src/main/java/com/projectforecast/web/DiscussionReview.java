package com.projectforecast.web;

import java.security.Principal;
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
@RequestMapping("/api/staff/discussions")
class DiscussionReview {
    private final JdbcClient db;

    DiscussionReview(JdbcClient db) {
        this.db = db;
    }

    record Entry(UUID id, String eventId, String author, String body, OffsetDateTime submittedAt, String state) {}
    enum Action { APPROVED, DECLINED, REMOVED }
    record Decision(Action action) {}

    @GetMapping
    public List<Entry> queue() {
        return db.sql("""
                select id,event_id,author,body,submitted_at,state from discovery_thread
                where state in ('PENDING','APPROVED') order by state desc,submitted_at,id
                """).query(Entry.class).list();
    }

    @PostMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void decide(Principal user, @PathVariable UUID id, @RequestBody Decision decision) {
        if (decision.action() == null) throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        boolean remove = decision.action() == Action.REMOVED;
        int changed = db.sql("""
                insert into discovery_moderation (comment_id,step,action,reviewer)
                select id,:step,:action,:reviewer from discovery_thread where id=:id and state=:expected
                on conflict do nothing
                """).param("id", id).param("step", remove ? 2 : 1).param("action", decision.action().name())
                .param("reviewer", user.getName()).param("expected", remove ? "APPROVED" : "PENDING").update();
        if (changed == 0) throw new ResponseStatusException(HttpStatus.CONFLICT, "Refresh the discussion queue.");
    }
}
