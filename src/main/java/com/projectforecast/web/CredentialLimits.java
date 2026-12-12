package com.projectforecast.web;

import java.time.Clock;
import java.time.OffsetDateTime;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.Semaphore;
import java.util.function.Supplier;

import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpHeaders;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;

/** Single-process admission control for the bounded synthetic cohort. */
@Component
@Profile("local-web")
final class CredentialLimits {
    private final Clock clock;
    private final JdbcClient db;
    private final Budget logins = new Budget(28, 8, 10);
    // One cohort may expire and be replaced within the same minute.
    private final Budget enrollments = new Budget(40, 8, 0);
    private final Budget recoveries = new Budget(20, 8, 0);
    private final Semaphore loginWork = new Semaphore(4);
    private final Semaphore enrollWork = new Semaphore(2);
    private final Semaphore resetWork = new Semaphore(2);

    CredentialLimits(Clock clock, JdbcClient db) {
        this.clock = clock;
        this.db = db;
    }

    <T> T login(String username, Supplier<T> authenticate) {
        if (!loginWork.tryAcquire()) throw invalidLogin();
        try {
            // The provider supplies Spring's already-trimmed username. All issued
            // identifiers are short, lowercase ASCII; don't retain untrusted keys.
            if (username == null || username.length() > 80 || !username.matches("[a-z0-9-]{1,80}")) {
                throw invalidLogin();
            }
            var subject = db.sql("select username from web_account where username = :username")
                    .param("username", username).query(String.class).optional().orElse(null);
            if (!logins.allow(clock, subject)) throw invalidLogin();
            return authenticate.get();
        } finally {
            loginWork.release();
        }
    }

    <T> T enroll(String code, Supplier<T> action) {
        return pilot(code, enrollWork, enrollments, """
                select i.username from pilot_invite i where i.token_hash = :digest and
                (i.expires_at > :now or exists (select 1 from pilot_member m where m.invite_hash = i.token_hash))
                """, action);
    }

    <T> T reset(String code, Supplier<T> action) {
        return pilot(code, resetWork, recoveries, """
                select trader_id from pilot_recovery where token_hash = :digest
                and used_at is null and not superseded and expires_at > :now
                """, action);
    }

    private <T> T pilot(String code, Semaphore work, Budget budget, String query, Supplier<T> action) {
        // Syntax/hash validation is cheap. Never allocate a key from a caller's code.
        byte[] digest = PilotRehearsal.hash(code);
        if (!work.tryAcquire()) throw busy();
        try {
            String subject = db.sql(query).param("digest", digest).param("now", OffsetDateTime.now(clock))
                    .query(String.class).optional().orElseThrow(PilotRehearsal::invalidCode);
            if (!budget.allow(clock, subject)) throw busy();
            // The service revalidates the capability under transaction locks.
            return action.get();
        } finally {
            work.release();
        }
    }

    private static BadCredentialsException invalidLogin() {
        return new BadCredentialsException("Invalid credentials");
    }

    private static ResponseStatusException busy() {
        return new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS, "Too many requests. Wait a minute and try again.") {
            @Override public HttpHeaders getHeaders() {
                var headers = new HttpHeaders();
                headers.set(HttpHeaders.RETRY_AFTER, "60");
                return headers;
            }
        };
    }

    /** Saturating counts; only server-resolved subjects may enter this bounded map. */
    static final class Budget {
        private final int maxSubjects, perSubject, unknownLimit;
        private final Map<String, Integer> counts = new HashMap<>();
        private long window = Long.MIN_VALUE;
        private int unknown;

        Budget(int maxSubjects, int perSubject, int unknownLimit) {
            this.maxSubjects = maxSubjects;
            this.perSubject = perSubject;
            this.unknownLimit = unknownLimit;
        }

        synchronized boolean allow(Clock clock, String subject) {
            long minute = Math.floorDiv(clock.instant().getEpochSecond(), 60);
            if (window != minute) {
                window = minute;
                counts.clear();
                unknown = 0;
            }
            if (subject == null) {
                if (unknown >= unknownLimit) return false;
                unknown++;
                return true;
            }
            int count = counts.getOrDefault(subject, 0);
            if (count >= perSubject || (count == 0 && counts.size() >= maxSubjects)) return false;
            counts.put(subject, count + 1);
            return true;
        }
    }
}
