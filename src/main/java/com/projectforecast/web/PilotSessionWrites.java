package com.projectforecast.web;

import java.util.function.Supplier;

import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;

@Component
@Profile("local-web")
class PilotSessionWrites {
    private final JdbcClient db;
    private final TransactionTemplate transaction;

    PilotSessionWrites(JdbcClient db, PlatformTransactionManager manager) {
        this.db = db;
        this.transaction = new TransactionTemplate(manager);
    }

    <T> T execute(Authentication authentication, Supplier<T> write) {
        return execute(authentication, write, false);
    }

    <T> T executeWithExclusiveMemberLock(Authentication authentication, Supplier<T> write) {
        return execute(authentication, write, true);
    }

    private <T> T execute(Authentication authentication, Supplier<T> write, boolean exclusive) {
        if (!(authentication.getPrincipal() instanceof LocalSecurity.PilotUser user)) {
            if (authentication.getAuthorities().stream().anyMatch(role -> "ROLE_PILOT_TRADER".equals(role.getAuthority()))) {
                throw expired();
            }
            return write.get();
        }
        return transaction.execute(status -> {
            // Acquire before domain locks. Recovery takes FOR UPDATE on this row.
            String lock = exclusive ? "for update" : "for share";
            var revision = db.sql("select session_revision from pilot_member where trader_id = :trader " + lock)
                    .param("trader", user.getUsername()).query(Long.class).optional();
            if (revision.isEmpty() || revision.orElseThrow() != user.revision()) {
                throw expired();
            }
            return write.get();
        });
    }

    private static ResponseStatusException expired() {
        return new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Pilot session has expired");
    }
}
