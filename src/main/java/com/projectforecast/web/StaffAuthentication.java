package com.projectforecast.web;

import java.nio.charset.StandardCharsets;
import java.security.InvalidKeyException;
import java.security.MessageDigest;
import java.time.Clock;
import java.time.Instant;
import java.util.Locale;

import javax.crypto.spec.SecretKeySpec;

import com.eatthepath.otp.TimeBasedOneTimePasswordGenerator;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.authentication.AuthenticationServiceException;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.authentication.dao.DaoAuthenticationProvider;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.crypto.password.PasswordEncoder;

final class StaffAuthentication extends DaoAuthenticationProvider {
    private static final TimeBasedOneTimePasswordGenerator TOTP = new TimeBasedOneTimePasswordGenerator();
    private static final long PERIOD = TOTP.getTimeStep().toSeconds();
    private final JdbcClient db;
    private final Clock clock;
    private final CredentialLimits limits;

    StaffAuthentication(UserDetailsService users, PasswordEncoder passwords, JdbcClient db, Clock clock, CredentialLimits limits) {
        super(users);
        setPasswordEncoder(passwords);
        this.db = db;
        this.clock = clock;
        this.limits = limits;
    }

    @Override
    public Authentication authenticate(Authentication request) {
        return limits.login(request.getName(), () -> super.authenticate(request));
    }

    @Override
    protected void additionalAuthenticationChecks(UserDetails user, UsernamePasswordAuthenticationToken request) {
        super.additionalAuthenticationChecks(user, request);
        if (user.getAuthorities().stream().noneMatch(role ->
                role.getAuthority().equals("ROLE_TRADER") || role.getAuthority().equals("ROLE_PILOT_TRADER"))) {
            var details = request.getDetails();
            if (!(details instanceof Code secondFactor) || !consume(user.getUsername(), secondFactor.value())) {
                throw new BadCredentialsException("Invalid credentials");
            }
        }
    }

    @Override
    protected Authentication createSuccessAuthentication(Object principal, Authentication request, UserDetails user) {
        // Spring normally retains details in the session. The one-time code is request-only.
        if (request instanceof UsernamePasswordAuthenticationToken login) {
            login.setDetails(null);
        }
        return super.createSuccessAuthentication(principal, request, user);
    }

    private boolean consume(String username, String code) {
        if (code == null || !code.matches("[0-9]{6}")) {
            return false;
        }
        byte[] secret = db.sql("select totp_secret from web_account where username = :user and role <> 'TRADER'")
                .param("user", username).query((row, i) -> row.getBytes(1)).optional().orElse(null);
        if (secret == null) {
            return false;
        }
        var key = new SecretKeySpec(secret, TOTP.getAlgorithm());
        long current = Math.floorDiv(clock.instant().getEpochSecond(), PERIOD);
        try {
            for (long step : new long[] {current, current - 1, current + 1}) {
                String expected = TOTP.generateOneTimePasswordString(key, Instant.ofEpochSecond(step * PERIOD), Locale.ROOT);
                if (MessageDigest.isEqual(expected.getBytes(StandardCharsets.US_ASCII), code.getBytes(StandardCharsets.US_ASCII))) {
                    return db.sql("""
                            update web_account set last_totp_step = :step where username = :user
                              and (last_totp_step is null or last_totp_step < :step)
                            """).param("user", username).param("step", step).update() == 1;
                }
            }
            return false;
        } catch (InvalidKeyException e) {
            throw new AuthenticationServiceException("Unable to verify local second factor", e);
        }
    }

    record Code(String value) {
        @Override public String toString() { return "Staff second factor"; }
    }
}
