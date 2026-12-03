package com.projectforecast;

import java.time.Instant;
import java.time.OffsetDateTime;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

@Component
public class PilotPolicy {
    public static final String MARKET = "pilot-rehearsal-award";
    public static final String TERRITORY = "NG-LA";
    public static final String TERMS = "rehearsal-terms-v1";
    public static final String PRIVACY = "rehearsal-privacy-v1";
    private final JdbcClient db;
    private final boolean configured;

    PilotPolicy(JdbcClient db, @Value("${forecast.pilot-rehearsal:false}") boolean configured) {
        this.db = db;
        this.configured = configured;
    }

    public boolean configured() {
        return configured;
    }

    public boolean isMember(String actor) {
        return db.sql("select exists(select 1 from pilot_member where trader_id = :actor)")
                .param("actor", actor).query(Boolean.class).single();
    }

    public Window status() {
        return window("");
    }

    public Window lockForOperator() {
        return window(" for update");
    }

    Window lockForTrade() {
        return window(" for share");
    }

    boolean acceptedCurrentPolicy(String actor) {
        return db.sql("""
                select exists(select 1 from pilot_member where trader_id = :actor and territory = :territory
                    and synthetic_adult and terms_version = :terms and privacy_version = :privacy)
                """).param("actor", actor).param("territory", TERRITORY).param("terms", TERMS).param("privacy", PRIVACY)
                .query(Boolean.class).single();
    }

    private Window window(String lock) {
        return db.sql("select starts_at, ends_at, paused from pilot_rehearsal where singleton" + lock)
                .query(Window.class).single();
    }

    public record Window(OffsetDateTime startsAt, OffsetDateTime endsAt, boolean paused) {
        public boolean active(Instant now) {
            return startsAt != null && !now.isBefore(startsAt.toInstant()) && now.isBefore(endsAt.toInstant());
        }
    }
}
