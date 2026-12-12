package com.projectforecast.web;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.OffsetDateTime;
import java.time.temporal.ChronoUnit;
import java.util.Base64;
import java.util.List;
import java.util.UUID;

import com.projectforecast.CreditLedger;
import com.projectforecast.PilotPolicy;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
@Profile("local-web")
class PilotRehearsal {
    private static final int COHORT_CAP = 20;
    private static final int SUPPORT_PAGE_SIZE = 20;
    private static final int ROUTINE_CASE_LIMIT = 3;
    private static final String CASE_COLUMNS = """
            select c.id::text as id, c.trader_id, c.topic, c.message, c.opened_at,
                r.message as reply, r.closed_at
            """;
    private final JdbcClient db;
    private final PilotPolicy policy;
    private final CreditLedger ledger;
    private final PasswordEncoder passwords;
    private final Clock clock;
    private final SecureRandom random = new SecureRandom();

    PilotRehearsal(JdbcClient db, PilotPolicy policy, CreditLedger ledger, PasswordEncoder passwords, Clock clock,
                   @Value("${server.address:}") String bindAddress) {
        if (policy.configured() && !List.of("127.0.0.1", "::1").contains(bindAddress)) {
            throw new IllegalStateException("The pilot rehearsal requires an explicit loopback server address");
        }
        this.db = db;
        this.policy = policy;
        this.ledger = ledger;
        this.passwords = passwords;
        this.clock = clock;
    }

    public Description describe() {
        var window = policy.status();
        boolean open = policy.configured() && window.active(clock.instant()) && !window.paused();
        return new Description(policy.configured(), open, PilotPolicy.TERMS, PilotPolicy.PRIVACY);
    }

    @Transactional
    public void start(String operator) {
        configured();
        var window = policy.lockForOperator();
        require(window.startsAt() == null, HttpStatus.CONFLICT, "This rehearsal already has a cohort window");
        var now = now();
        var end = now.plusHours(336);
        db.sql("update pilot_rehearsal set starts_at = :now, ends_at = :end, paused = false where singleton")
                .param("now", now).param("end", end).update();
        db.sql("""
                insert into market(id, category, question, closes_at, publication_state, pilot_only)
                values (:market, 'ENTERTAINMENT', 'Will Northlight win the rehearsal film award?', :end, 'OPEN', true)
                """).param("market", PilotPolicy.MARKET).param("end", end).update();
        db.sql("""
                insert into market_rule(market_id, evidence_source, rule_text)
                values (:market, 'Rehearsal Awards results bulletin',
                    'YES if the fictional final bulletin names Northlight as a best-film winner. NO if it names another winner and omits Northlight. If both sources are unavailable after the evidence deadline or confirm cancellation, VOID is available.')
                """).param("market", PilotPolicy.MARKET).update();
        db.sql("""
                insert into resolution_terms(market_id, fallback_source, evidence_deadline)
                values (:market, 'Rehearsal Awards bulletin mirror', :deadline)
                """).param("market", PilotPolicy.MARKET).param("deadline", end.plusHours(24)).update();
        db.sql("insert into credit_account(id) values (:id)").param("id", "collateral/" + PilotPolicy.MARKET).update();
        audit(operator, "START", null, now);
    }

    @Transactional
    public Token invite(String operator) {
        configured();
        var window = policy.lockForOperator();
        var now = now();
        active(window, now);
        require(occupied(now) < COHORT_CAP, HttpStatus.CONFLICT, "The rehearsal cohort has reached its cap");
        var expires = earliest(now.plusHours(24), window.endsAt());
        String code = randomCode();
        String username = "pilot-" + UUID.randomUUID().toString();
        db.sql("""
                insert into pilot_invite(token_hash, username, issued_by, issued_at, expires_at)
                values (:hash, :username, :operator, :now, :expires)
                """).param("hash", hash(code)).param("username", username).param("operator", operator)
                .param("now", now).param("expires", expires).update();
        return new Token(username, code, expires);
    }

    @Transactional
    public Enrollment enroll(EnrollInput input) {
        configured();
        var window = policy.lockForOperator();
        var now = now();
        require(PilotPolicy.TERRITORY.equals(input.territory()) && input.syntheticAdult(),
                HttpStatus.FORBIDDEN, "The synthetic adult and Lagos eligibility checks must pass");
        require(input.acceptedTerms() && input.acknowledgedPrivacy()
                        && PilotPolicy.TERMS.equals(input.termsVersion()) && PilotPolicy.PRIVACY.equals(input.privacyVersion()),
                HttpStatus.BAD_REQUEST, "Acknowledge the current rehearsal terms and privacy notice");
        String password = checkedPassword(input.password());
        byte[] digest = hash(input.code());
        var invite = db.sql("select username, expires_at from pilot_invite where token_hash = :digest")
                .param("digest", digest).query(Invite.class).optional().orElseThrow(PilotRehearsal::invalidCode);
        var existing = db.sql("""
                select w.password_hash from pilot_member m join web_account w on w.trader_id = m.trader_id
                where m.invite_hash = :digest
                """).param("digest", digest).query(String.class).optional();
        if (existing.isPresent()) {
            require(passwords.matches(password, existing.orElseThrow()), HttpStatus.CONFLICT, "Invitation already used");
            return new Enrollment(invite.username());
        }
        active(window, now);
        if (!invite.expiresAt().isAfter(now)) throw invalidCode();
        String name = invite.username();
        db.sql("insert into trader(id, eligible) values (:id, true)").param("id", name).update();
        db.sql("""
                insert into web_account(username, password_hash, role, trader_id) values (:id, :password, 'PILOT_TRADER', :id)
                """).param("id", name).param("password", passwords.encode(password)).update();
        db.sql("""
                insert into pilot_member(trader_id, invite_hash, territory, synthetic_adult, terms_version, privacy_version, accepted_at)
                values (:id, :digest, :territory, true, :terms, :privacy, :now)
                """).param("id", name).param("digest", digest).param("territory", PilotPolicy.TERRITORY)
                .param("terms", PilotPolicy.TERMS).param("privacy", PilotPolicy.PRIVACY).param("now", now).update();
        db.sql("insert into credit_account(id) values (:available), (:reserved)")
                .param("available", "available/" + name).param("reserved", "reserved/" + name).update();
        ledger.grantPilotCredits(name);
        return new Enrollment(name);
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public Board board() {
        var window = policy.status();
        var now = now();
        return new Board(policy.configured(), window, window.active(now.toInstant()), occupied(now),
                db.sql("select count(*) from pilot_member").query(Long.class).single(),
                COHORT_CAP);
    }

    public SupportPage ownCases(String trader, Long before) {
        return supportPage("""
                from pilot_support_case c left join pilot_support_reply r on r.case_id = c.id
                where c.trader_id = :trader
                """, "c.id", trader, before);
    }

    public SupportPage operatorCases(boolean closed, Long before) {
        if (closed) {
            return supportPage("""
                    from pilot_support_reply r join pilot_support_case c on c.id = r.case_id
                    where true
                    """, "r.case_id", null, before);
        }
        return supportPage("""
                from pilot_support_open_case q join pilot_support_case c on c.id = q.case_id
                left join pilot_support_reply r on r.case_id = q.case_id
                where true
                """, "q.case_id", null, before);
    }

    private SupportPage supportPage(String from, String id, String trader, Long before) {
        require(before == null || before > 0, HttpStatus.BAD_REQUEST, "Invalid support case cursor");
        var query = db.sql(CASE_COLUMNS + from + (before == null ? "" : " and " + id + " < :before")
                + " order by " + id + " desc limit :limit").param("limit", SUPPORT_PAGE_SIZE + 1);
        if (trader != null) query = query.param("trader", trader);
        if (before != null) query = query.param("before", before);
        var cases = query.query(SupportCase.class).list();
        if (cases.size() <= SUPPORT_PAGE_SIZE) return new SupportPage(cases, null);
        return new SupportPage(cases.subList(0, SUPPORT_PAGE_SIZE), cases.get(SUPPORT_PAGE_SIZE - 1).id());
    }

    @Transactional
    public String openCase(String trader, CaseInput input) {
        require(input.topic() != null, HttpStatus.BAD_REQUEST, "Choose a support topic");
        String body = message(input.message());
        // The authenticated path already owns this lock. Take it here as well
        // so callers of the service share the same quota enforcement.
        lockMember(trader);
        boolean account = input.topic() == Topic.ACCOUNT;
        long open = db.sql("""
                select count(*) from pilot_support_open_case q join pilot_support_case c on c.id = q.case_id
                where c.trader_id = :trader and (c.topic = 'ACCOUNT') = :account
                """).param("trader", trader).param("account", account).query(Long.class).single();
        require(open < (account ? 1 : ROUTINE_CASE_LIMIT), HttpStatus.CONFLICT,
                account ? "An account access case is already open. Use your existing case."
                        : "You already have three open routine support cases.");
        var openedAt = now();
        if (!account) {
            long recent = db.sql("""
                    select count(*) from pilot_support_case
                    where trader_id = :trader and topic <> 'ACCOUNT' and opened_at > :cutoff
                    """).param("trader", trader).param("cutoff", openedAt.minusHours(1)).query(Long.class).single();
            require(recent < ROUTINE_CASE_LIMIT, HttpStatus.TOO_MANY_REQUESTS,
                    "You can open three routine support cases per hour. Try again later.");
        }
        return db.sql("""
                with opened as (
                    insert into pilot_support_case(trader_id, topic, message, opened_at)
                    values (:trader, :topic, :message, :now) returning id
                )
                insert into pilot_support_open_case(case_id)
                select id from opened returning case_id::text
                """).param("trader", trader).param("topic", input.topic().name())
                .param("message", body).param("now", openedAt).query(String.class).single();
    }

    @Transactional
    public void reply(String operator, long id, String reply) {
        configured();
        lockCase(id);
        int written = db.sql("""
                insert into pilot_support_reply(case_id, operator, message, closed_at)
                select id, :operator, :message, :now from pilot_support_case where id = :id
                on conflict (case_id) do nothing
                """).param("operator", operator).param("message", message(reply)).param("now", now())
                .param("id", id).update();
        require(written == 1, HttpStatus.CONFLICT, "The case is unavailable or closed");
        db.sql("delete from pilot_support_open_case where case_id = :id").param("id", id).update();
    }

    @Transactional
    public Token recovery(String operator, long id, boolean verifiedSyntheticCase) {
        configured();
        require(verifiedSyntheticCase, HttpStatus.BAD_REQUEST, "Confirm the synthetic account check");
        lockCase(id);
        String trader = db.sql("""
                select c.trader_id from pilot_support_case c where c.id = :id and c.topic = 'ACCOUNT'
                and not exists (select 1 from pilot_support_reply r where r.case_id = c.id)
                """).param("id", id).query(String.class).optional()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.CONFLICT, "Open account support case required"));
        lockMember(trader);
        var now = now();
        var expires = now.plusMinutes(15);
        db.sql("update pilot_recovery set superseded = true where trader_id = :trader and used_at is null and not superseded")
                .param("trader", trader).update();
        String code = randomCode();
        db.sql("""
                insert into pilot_recovery(token_hash, trader_id, issued_by, issued_at, expires_at)
                values (:hash, :trader, :actor, :now, :expires)
                """).param("hash", hash(code)).param("trader", trader).param("actor", operator)
                .param("now", now).param("expires", expires).update();
        audit(operator, "RECOVERY_ISSUED", trader, now);
        return new Token(trader, code, expires);
    }

    @Transactional
    public void reset(ResetInput input) {
        configured();
        byte[] digest = hash(input.code());
        String password = checkedPassword(input.password());
        String trader = db.sql("select trader_id from pilot_recovery where token_hash = :digest")
                .param("digest", digest).query(String.class).optional().orElseThrow(PilotRehearsal::invalidCode);
        lockMember(trader);
        var now = now();
        int consumed = db.sql("""
                update pilot_recovery set used_at = :now
                where token_hash = :digest and used_at is null and not superseded and expires_at > :now
                """).param("digest", digest).param("now", now).update();
        if (consumed != 1) throw invalidCode();
        int updated = db.sql("update web_account set password_hash = :password where username = :trader and role = 'PILOT_TRADER'")
                .param("password", passwords.encode(password)).param("trader", trader).update();
        if (updated != 1) throw new IllegalStateException("Pilot recovery account is unavailable");
        db.sql("update pilot_member set session_revision = session_revision + 1 where trader_id = :trader")
                .param("trader", trader).update();
        audit(trader, "PASSWORD_RESET", trader, now);
    }

    private long occupied(OffsetDateTime now) {
        return db.sql("""
                select count(*) from pilot_invite i where i.expires_at > :now or
                    exists (select 1 from pilot_member m where m.invite_hash = i.token_hash)
                """).param("now", now).query(Long.class).single();
    }

    private void lockMember(String trader) {
        db.sql("select trader_id from pilot_member where trader_id = :trader for update")
                .param("trader", trader).query(String.class).single();
    }

    private void lockCase(long id) {
        db.sql("select id from pilot_support_case where id = :id for update").param("id", id)
                .query(Long.class).optional()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Support case is unavailable"));
    }

    void configured() {
        require(policy.configured(), HttpStatus.FORBIDDEN, "The local pilot rehearsal is disabled");
    }

    private static void active(PilotPolicy.Window window, OffsetDateTime now) {
        require(window.active(now.toInstant()) && !window.paused(), HttpStatus.CONFLICT, "Pilot enrollment is unavailable");
    }

    private void audit(String actor, String action, String subject, OffsetDateTime now) {
        db.sql("insert into pilot_audit(actor, action, subject, occurred_at) values (:actor, :action, :subject, :now)")
                .param("actor", actor).param("action", action).param("subject", subject).param("now", now).update();
    }

    private OffsetDateTime now() {
        return OffsetDateTime.now(clock).truncatedTo(ChronoUnit.MICROS);
    }

    private String randomCode() {
        byte[] bytes = new byte[32];
        random.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    static byte[] hash(String code) {
        if (code == null || !code.matches("[A-Za-z0-9_-]{43}")) throw invalidCode();
        try {
            return MessageDigest.getInstance("SHA-256").digest(code.getBytes(StandardCharsets.US_ASCII));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 is unavailable", e);
        }
    }

    private static String checkedPassword(String password) {
        require(password != null && !password.isBlank() && password.length() >= 12
                && password.indexOf(0) < 0 && password.getBytes(StandardCharsets.UTF_8).length <= 64,
                HttpStatus.BAD_REQUEST, "Use a password from 12 characters to 64 UTF-8 bytes");
        return password;
    }

    private static String message(String message) {
        require(message != null && !message.isBlank() && message.strip().length() <= 800 && message.indexOf(0) < 0,
                HttpStatus.BAD_REQUEST, "Enter a synthetic message of 1–800 characters");
        return message.strip();
    }

    private static OffsetDateTime earliest(OffsetDateTime left, OffsetDateTime right) {
        return left.isBefore(right) ? left : right;
    }

    static ResponseStatusException invalidCode() {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, "Code is invalid or unavailable");
    }

    private static void require(boolean condition, HttpStatus code, String message) {
        if (!condition) throw new ResponseStatusException(code, message);
    }

    enum Topic { ACCOUNT, TRADING, RESOLUTION, ACCESSIBILITY }
    record Description(boolean configured, boolean enrollmentOpen, String termsVersion, String privacyVersion) {}
    record EnrollInput(String code, String password, String territory, boolean syntheticAdult, String termsVersion,
                       String privacyVersion, boolean acceptedTerms, boolean acknowledgedPrivacy) {
        @Override public String toString() { return "Pilot enrollment request"; }
    }
    record ResetInput(String code, String password) {
        @Override public String toString() { return "Pilot recovery request"; }
    }
    record Enrollment(String username) {}
    record Token(String username, String code, OffsetDateTime expiresAt) {
        @Override public String toString() { return "Pilot code issuance"; }
    }
    record CaseInput(Topic topic, String message) {}
    record SupportCase(String id, String traderId, String topic, String message, OffsetDateTime openedAt,
                       String reply, OffsetDateTime closedAt) {}
    record SupportPage(List<SupportCase> cases, String nextBefore) {}
    record Board(boolean configured, PilotPolicy.Window window, boolean active, long occupied, long enrolled, int cap) {}
    private record Invite(String username, OffsetDateTime expiresAt) {}
}
