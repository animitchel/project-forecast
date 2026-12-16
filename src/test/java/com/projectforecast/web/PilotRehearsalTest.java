package com.projectforecast.web;

import java.nio.file.Path;
import java.nio.file.Files;
import java.net.CookieManager;
import java.net.CookiePolicy;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.Properties;
import java.util.Locale;
import java.util.List;
import java.util.ArrayList;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import javax.crypto.spec.SecretKeySpec;
import com.eatthepath.otp.TimeBasedOneTimePasswordGenerator;
import org.apache.commons.codec.binary.Base32;
import tools.jackson.databind.json.JsonMapper;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.UUID;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import com.projectforecast.ForecastApplication;
import com.projectforecast.web.LiquidityInvestigations.Change;
import com.projectforecast.IsolatedSchemas;
import com.projectforecast.PilotPolicy;
import com.projectforecast.Settlement;
import com.projectforecast.TradeCommand;
import com.projectforecast.TradingEngine;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.support.GenericApplicationContext;
import org.springframework.dao.ConcurrencyFailureException;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;

import static com.projectforecast.TradeCommand.Operation.MINT;
import static com.projectforecast.TradeCommand.Outcome.YES;
import static com.projectforecast.TradeCommand.Side.BUY;
import static com.projectforecast.TradeCommand.Side.SELL;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PilotRehearsalTest {
    private static final String OPERATOR = "pilot-operator";
    private static final String REVIEWER = "pilot-resume-reviewer";
    private static final String MARKET = PilotPolicy.MARKET;
    private static final String PASSWORD = "synthetic-test-passphrase";
    @TempDir Path temp;

    @Test
    void defaultConfigurationRejectsActivationAndEnrollment() {
        try (var f = new Fixture(temp, false)) {
            assertThat(f.pilot.describe().configured()).isFalse();
            assertThatThrownBy(() -> f.pilot.start(OPERATOR)).hasMessageContaining("disabled");
            assertThatThrownBy(() -> f.pilot.enroll(input("unused", PilotPolicy.TERRITORY, true, true)))
                    .hasMessageContaining("disabled");
            assertThat(f.pilot.board().enrolled()).isZero();
            assertThat(f.amount("issuance")).isEqualTo(-2000);
            assertThat(f.snapshot().state()).isEqualTo("DISABLED");
            assertThat(f.snapshot().checks()).isEmpty();
            assertThat(f.metrics().state()).isEqualTo("DISABLED");
            assertThat(f.metrics().trading()).isNull();
            assertThatThrownBy(() -> f.incidents.pause(OPERATOR, "Synthetic incident.")).hasMessageContaining("disabled");
        }
    }

    @Test
    void authenticationAttemptsCannotExhaustUnrelatedAccountOrCapabilityBudgets() throws Exception {
        try (var f = new Fixture(temp, true)) {
            var properties = new Properties();
            try (var reader = Files.newBufferedReader(temp.resolve("accounts.properties"))) {
                properties.load(reader);
            }
            var attack = new HttpSession(f);
            // The original shared quota blocks Bob after this sequence. Whitespace
            // variants must use the same budget as the provider's trimmed name.
            for (int i = 0; i < 35; i++) {
                assertThat(attack.login(i % 2 == 0 ? "alice" : " alice ", "bad-password", "")).isEqualTo(401);
            }
            assertThat(new HttpSession(f).login("alice", properties.getProperty("alice"), "")).isEqualTo(401);
            for (int i = 0; i < 35; i++) {
                assertThat(attack.login("unknown-" + i, "bad-password", "")).isEqualTo(401);
            }
            assertThat(new HttpSession(f).login("bob", properties.getProperty("bob"), "")).isEqualTo(204);
            var staff = new HttpSession(f);
            assertThat(staff.login(OPERATOR, properties.getProperty(OPERATOR), "")).isEqualTo(401);
            var otp = new TimeBasedOneTimePasswordGenerator();
            var key = new SecretKeySpec(new Base32().decode(properties.getProperty(OPERATOR + ".otp")), otp.getAlgorithm());
            String code = otp.generateOneTimePasswordString(key, f.clock.instant(), Locale.ROOT);
            assertThat(staff.login(OPERATOR, properties.getProperty(OPERATOR), code)).isEqualTo(204);

            f.pilot.start(OPERATOR);
            var one = f.pilot.invite(OPERATOR);
            var two = f.pilot.invite(OPERATOR);
            for (int i = 0; i < 25; i++) {
                String invalid = "A".repeat(40) + String.format("%03d", i);
                assertThat(attack.json("/pilot/enroll", input(invalid, PilotPolicy.TERRITORY, true, true))).isEqualTo(400);
                assertThat(attack.json("/pilot/reset", new PilotRehearsal.ResetInput(invalid, PASSWORD))).isEqualTo(400);
            }
            for (int i = 0; i < 8; i++) {
                assertThat(attack.json("/pilot/enroll", input(one.code(), "OTHER", true, true))).isEqualTo(403);
            }
            assertThat(attack.json("/pilot/enroll", input(one.code(), PilotPolicy.TERRITORY, true, true))).isEqualTo(429);
            // A separate valid invite remains usable despite the spray and exhausted subject.
            assertThat(new HttpSession(f).json("/pilot/enroll", input(two.code(), PilotPolicy.TERRITORY, true, true))).isEqualTo(200);
            long id = Long.parseLong(f.pilot.openCase(two.username(),
                    new PilotRehearsal.CaseInput(PilotRehearsal.Topic.ACCOUNT, "Synthetic recovery request.")));
            var recovery = f.pilot.recovery(OPERATOR, id, true);
            var replacement = new PilotRehearsal.ResetInput(recovery.code(), "synthetic-replacement-passphrase");
            assertThat(new HttpSession(f).json("/pilot/reset", replacement)).isEqualTo(204);
            assertThat(attack.json("/pilot/reset", replacement)).isEqualTo(400);
            assertThat(new HttpSession(f).login(two.username(), replacement.password(), "")).isEqualTo(204);
            assertThat(f.amount("available/" + two.username())).isEqualTo(1000);
            assertThat(f.pilot.board().enrolled()).isEqualTo(1);
            f.clock.now = f.clock.now.plusSeconds(60);
            assertThat(new HttpSession(f).login("alice", properties.getProperty("alice"), "")).isEqualTo(204);
            assertThat(attack.json("/pilot/enroll", input(one.code(), PilotPolicy.TERRITORY, true, true))).isEqualTo(200);
            long otherCase = Long.parseLong(f.pilot.openCase(one.username(),
                    new PilotRehearsal.CaseInput(PilotRehearsal.Topic.ACCOUNT, "Synthetic recovery isolation.")));
            var firstRecovery = f.pilot.recovery(OPERATOR, otherCase, true);
            var secondRecovery = f.pilot.recovery(OPERATOR, id, true);
            for (int i = 0; i < 8; i++) {
                assertThat(attack.json("/pilot/reset", new PilotRehearsal.ResetInput(firstRecovery.code(), "short"))).isEqualTo(400);
            }
            assertThat(attack.json("/pilot/reset", new PilotRehearsal.ResetInput(firstRecovery.code(), PASSWORD))).isEqualTo(429);
            assertThat(new HttpSession(f).json("/pilot/reset",
                    new PilotRehearsal.ResetInput(secondRecovery.code(), PASSWORD))).isEqualTo(204);
            f.clock.now = f.clock.now.plusSeconds(60);
            assertThat(attack.json("/pilot/reset", new PilotRehearsal.ResetInput(firstRecovery.code(), PASSWORD))).isEqualTo(204);
            f.assertHealthy();
        }
    }

    @Test
    void credentialWorkPermitsAreBoundedAndReleased() throws Exception {
        try (var f = new Fixture(temp, true); var pool = Executors.newFixedThreadPool(4)) {
            var limits = f.ctx.getBean(CredentialLimits.class);
            var entered = new CountDownLatch(4);
            var release = new CountDownLatch(1);
            java.util.function.Supplier<Boolean> work = () -> {
                entered.countDown();
                try {
                    if (!release.await(5, TimeUnit.SECONDS)) throw new IllegalStateException("test timed out");
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    throw new IllegalStateException(e);
                }
                return true;
            };
            var first = pool.submit(() -> limits.login("alice", work));
            var second = pool.submit(() -> limits.login("bob", work));
            var third = pool.submit(() -> limits.login(OPERATOR, work));
            var fourth = pool.submit(() -> limits.login(REVIEWER, work));
            try {
                assertThat(entered.await(5, TimeUnit.SECONDS)).isTrue();
                assertThatThrownBy(() -> limits.login("market-author", () -> true))
                        .isInstanceOf(org.springframework.security.authentication.BadCredentialsException.class);
            } finally {
                release.countDown();
            }
            for (var future : java.util.List.of(first, second, third, fourth)) {
                assertThat(future.get(5, TimeUnit.SECONDS)).isTrue();
            }
            assertThatThrownBy(() -> limits.login(OPERATOR, () -> { throw new IllegalStateException(); }))
                    .isInstanceOf(IllegalStateException.class);
            assertThat(limits.login(OPERATOR, () -> true)).isTrue();
        }
    }

    @Test
    void recoveryCommitRejectsAnAlreadyAdmittedOrder() throws Exception {
        try (var f = new Fixture(temp, true); var pool = Executors.newFixedThreadPool(2)) {
            f.pilot.start(OPERATOR);
            String trader = f.enroll();
            var oldSession = new HttpSession(f);
            assertThat(oldSession.login(trader, PASSWORD, "")).isEqualTo(204);
            var reset = recoveryInput(f, trader);
            var recoveryPid = new CompletableFuture<Integer>();
            var commitRecovery = new CountDownLatch(1);
            var recovery = pool.submit(() -> inTransaction(f, () -> {
                f.pilot.reset(reset);
                recoveryPid.complete(backendPid(f));
                awaitCommit(commitRecovery);
            }));
            java.util.concurrent.Future<Integer> order;
            try {
                int blocker = recoveryPid.get(5, TimeUnit.SECONDS);
                order = pool.submit(() -> oldSession.json("/markets/" + MARKET + "/orders", buyOrder(), "stale-order"));
                awaitBlockedBackend(f, blocker);
            } finally {
                commitRecovery.countDown();
            }
            recovery.get(5, TimeUnit.SECONDS);
            assertThat(order.get(5, TimeUnit.SECONDS)).isEqualTo(401);
            assertThat(commandCount(f, trader)).isZero();
            assertThat(f.db.sql("select count(*) from trade_order where trader_id = :trader")
                    .param("trader", trader).query(Long.class).single()).isZero();
            assertThat(f.amount("available/" + trader)).isEqualTo(1000);
            assertThat(f.amount("reserved/" + trader)).isZero();
            f.assertHealthy();
        }
    }

    @Test
    void admittedOrderCommitsBeforeRecoveryAndFreshSessionCanCancelDuringPause() throws Exception {
        try (var f = new Fixture(temp, true); var pool = Executors.newFixedThreadPool(3)) {
            f.pilot.start(OPERATOR);
            String trader = f.enroll();
            var oldSession = new HttpSession(f);
            assertThat(oldSession.login(trader, PASSWORD, "")).isEqualTo(204);
            var reset = recoveryInput(f, trader);
            var marketLockPid = new CompletableFuture<Integer>();
            var releaseMarket = new CountDownLatch(1);
            // Hold the market lock so the HTTP write keeps its session lock while waiting.
            var marketLock = pool.submit(() -> inTransaction(f, () -> {
                f.db.sql("select id from market where id = :market for update")
                        .param("market", MARKET).query(String.class).single();
                marketLockPid.complete(backendPid(f));
                awaitCommit(releaseMarket);
            }));
            var recoverySession = new HttpSession(f);
            java.util.concurrent.Future<Integer> order;
            java.util.concurrent.Future<Integer> recovery;
            try {
                int blocker = marketLockPid.get(5, TimeUnit.SECONDS);
                order = pool.submit(() -> oldSession.json("/markets/" + MARKET + "/orders", buyOrder(), "committed-order"));
                int writerPid = awaitBlockedBackend(f, blocker);
                recovery = pool.submit(() -> recoverySession.json("/pilot/reset", reset));
                awaitBlockedBackend(f, writerPid);
            } finally {
                releaseMarket.countDown();
            }
            marketLock.get(5, TimeUnit.SECONDS);
            assertThat(order.get(5, TimeUnit.SECONDS)).isEqualTo(200);
            assertThat(recovery.get(5, TimeUnit.SECONDS)).isEqualTo(204);
            assertThat(commandCount(f, trader)).isEqualTo(1);
            assertThat(f.amount("reserved/" + trader)).isEqualTo(60);
            long sequence = f.db.sql("select sequence from trade_order where trader_id = :trader")
                    .param("trader", trader).query(Long.class).single();

            f.incidents.pause(OPERATOR, "Synthetic recovery drill.");
            String cancel = "/markets/" + MARKET + "/orders/" + sequence + "/cancel";
            assertThat(recoverySession.login(trader, reset.password(), "")).isEqualTo(204);
            assertThat(recoverySession.json(cancel, Map.of(), "cancel-order")).isEqualTo(200);
            assertThat(recoverySession.json(cancel, Map.of(), "cancel-order")).isEqualTo(200);
            assertThat(commandCount(f, trader)).isEqualTo(2);
            assertThat(f.amount("available/" + trader)).isEqualTo(1000);
            assertThat(f.amount("reserved/" + trader)).isZero();
            f.assertHealthy();
        }
    }

    private static Map<String, Object> buyOrder() {
        return Map.of("outcome", "YES", "side", "BUY", "price", 60, "quantity", 1);
    }

    private static PilotRehearsal.ResetInput recoveryInput(Fixture f, String trader) {
        long id = Long.parseLong(f.pilot.openCase(trader,
                new PilotRehearsal.CaseInput(PilotRehearsal.Topic.ACCOUNT, "Synthetic recovery request.")));
        return new PilotRehearsal.ResetInput(f.pilot.recovery(OPERATOR, id, true).code(),
                "synthetic-replacement-passphrase");
    }

    private static long commandCount(Fixture f, String trader) {
        return f.db.sql("select count(*) from trade_command where actor = :trader")
                .param("trader", trader).query(Long.class).single();
    }

    private static void inTransaction(Fixture f, Runnable action) {
        new TransactionTemplate(f.ctx.getBean(PlatformTransactionManager.class))
                .executeWithoutResult(status -> action.run());
    }

    private static int backendPid(Fixture f) {
        return f.db.sql("select pg_backend_pid()").query(Integer.class).single();
    }

    private static int awaitBlockedBackend(Fixture f, int blocker) throws InterruptedException {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
        while (System.nanoTime() < deadline) {
            var blocked = f.db.sql("""
                    select pid from pg_stat_activity where :blocker = any(pg_blocking_pids(pid))
                    """).param("blocker", blocker).query(Integer.class).optional();
            if (blocked.isPresent()) return blocked.orElseThrow();
            Thread.sleep(10);
        }
        throw new AssertionError("Expected a transaction waiting on the controlled database lock");
    }

    private static void awaitCommit(CountDownLatch release) {
        try {
            if (!release.await(10, TimeUnit.SECONDS)) throw new AssertionError("Timed out waiting to commit");
        } catch (InterruptedException error) {
            Thread.currentThread().interrupt();
            throw new AssertionError("Interrupted waiting to commit", error);
        }
    }

    @Test
    void supportPagesKeepStableBoundariesAndSeparatePendingFromHistory() throws Exception {
        try (var f = new Fixture(temp, true)) {
            f.pilot.start(OPERATOR);
            String trader = f.enroll();
            var closedIds = new ArrayList<String>();
            for (int i = 0; i < 45; i++) {
                String id = f.pilot.openCase(trader, supportCase(PilotRehearsal.Topic.ACCOUNT));
                f.pilot.reply(OPERATOR, Long.parseLong(id), "Synthetic account reply.");
                closedIds.addFirst(id);
            }

            var pendingIds = new ArrayList<String>();
            for (int i = 0; i < 7; i++) {
                String participant = f.enroll();
                for (int j = 0; j < 3; j++) {
                    pendingIds.addFirst(f.pilot.openCase(participant, supportCase(PilotRehearsal.Topic.TRADING)));
                }
            }

            var first = f.pilot.ownCases(trader, null);
            assertThat(first.cases()).extracting(PilotRehearsal.SupportCase::id)
                    .containsExactlyElementsOf(closedIds.subList(0, 20));
            assertThat(first.nextBefore()).isEqualTo(closedIds.get(19));
            // Newer inserts leave an existing cursor's older page unchanged.
            String newer = f.pilot.openCase(trader, supportCase(PilotRehearsal.Topic.ACCOUNT));
            pendingIds.addFirst(newer);
            var second = f.pilot.ownCases(trader, Long.parseLong(first.nextBefore()));
            assertThat(second.cases()).extracting(PilotRehearsal.SupportCase::id)
                    .containsExactlyElementsOf(closedIds.subList(20, 40));
            var last = f.pilot.ownCases(trader, Long.parseLong(second.nextBefore()));
            assertThat(last.cases()).extracting(PilotRehearsal.SupportCase::id)
                    .containsExactlyElementsOf(closedIds.subList(40, 45));
            assertThat(last.nextBefore()).isNull();

            var pendingPage = f.pilot.operatorCases(false, null);
            assertThat(pendingPage.cases()).extracting(PilotRehearsal.SupportCase::id)
                    .containsExactlyElementsOf(pendingIds.subList(0, 20));
            assertThat(f.pilot.operatorCases(false, Long.parseLong(pendingPage.nextBefore())).cases())
                    .extracting(PilotRehearsal.SupportCase::id).containsExactlyElementsOf(pendingIds.subList(20, 22));
            var history = f.pilot.operatorCases(true, null);
            assertThat(history.cases()).extracting(PilotRehearsal.SupportCase::id)
                    .containsExactlyElementsOf(closedIds.subList(0, 20));
            assertThat(f.pilot.operatorCases(true, Long.parseLong(history.nextBefore())).cases())
                    .extracting(PilotRehearsal.SupportCase::id).containsExactlyElementsOf(closedIds.subList(20, 40));

            var session = new HttpSession(f);
            assertThat(session.login(trader, PASSWORD, "")).isEqualTo(204);
            var response = session.get("/pilot/support?before=" + first.nextBefore());
            assertThat(response.statusCode()).isEqualTo(200);
            var page = new JsonMapper().readTree(response.body());
            assertThat(page.get("cases").size()).isEqualTo(20);
            assertThat(page.get("cases").get(0).get("id").asText()).isEqualTo(closedIds.get(20));
            assertThat(session.get("/pilot/support?before=0").statusCode()).isEqualTo(400);
            assertThat(session.get("/staff/pilot/support").statusCode()).isEqualTo(403);
        }
    }

    @Test
    void concurrentRoutineCasesRespectTheCapAndLeaveAccountRecoveryAvailable() throws Exception {
        try (var f = new Fixture(temp, true); var pool = Executors.newFixedThreadPool(4)) {
            f.pilot.start(OPERATOR);
            String trader = f.enroll();
            var session = new HttpSession(f);
            assertThat(session.login(trader, PASSWORD, "")).isEqualTo(204);
            var routine = supportCase(PilotRehearsal.Topic.TRADING);
            String first = f.pilot.openCase(trader, routine);
            f.pilot.openCase(trader, routine);

            raceRoutineCases(pool, List.of(session, session, session, session));
            assertThat(f.pilot.operatorCases(false, null).cases()).hasSize(3);

            var account = supportCase(PilotRehearsal.Topic.ACCOUNT);
            assertThat(session.json("/pilot/support", account)).isEqualTo(201);
            assertThat(session.json("/pilot/support", account)).isEqualTo(409);
            long accountCase = Long.parseLong(f.pilot.ownCases(trader, null).cases().getFirst().id());
            var code = f.pilot.recovery(OPERATOR, accountCase, true).code();
            f.pilot.reply(OPERATOR, accountCase, "Synthetic identity check complete.");
            var reset = new PilotRehearsal.ResetInput(code, "synthetic-replacement-passphrase");
            var recovered = new HttpSession(f);
            assertThat(recovered.json("/pilot/reset", reset)).isEqualTo(204);
            assertThat(recovered.login(trader, reset.password(), "")).isEqualTo(204);
            assertThat(session.get("/pilot/support").statusCode()).isEqualTo(401);
            assertThat(f.amount("available/" + trader)).isEqualTo(1000);

            f.pilot.reply(OPERATOR, Long.parseLong(first), "Routine case closed.");
            assertThat(recovered.json("/pilot/support", routine)).isEqualTo(429);
            f.clock.now = f.clock.now.plus(1, ChronoUnit.HOURS);
            assertThat(recovered.json("/pilot/support", routine)).isEqualTo(201);
        }
    }

    private static void raceRoutineCases(ExecutorService pool, List<HttpSession> clients) throws Exception {
        var start = new CyclicBarrier(4);
        var attempts = new ArrayList<java.util.concurrent.Future<Integer>>();
        for (var session : clients) {
            attempts.add(pool.submit(() -> {
                start.await(5, TimeUnit.SECONDS);
                return session.json("/pilot/support", supportCase(PilotRehearsal.Topic.TRADING));
            }));
        }
        var statuses = new ArrayList<Integer>();
        for (var attempt : attempts) statuses.add(attempt.get(10, TimeUnit.SECONDS));
        assertThat(statuses).containsExactlyInAnyOrder(201, 409, 409, 409);
    }

    @Test
    void firstWritesInOneHundredFreshSessionsRespectTheQuota() throws Exception {
        try (var f = new Fixture(temp, true); var pool = Executors.newFixedThreadPool(4)) {
            f.pilot.start(OPERATOR);
            String trader = f.enroll();
            var routine = supportCase(PilotRehearsal.Topic.TRADING);
            for (int round = 1; round <= 100; round++) {
                f.pilot.openCase(trader, routine);
                f.pilot.openCase(trader, routine);
                try (var session = new HttpSession(f)) {
                    assertThat(session.login(trader, PASSWORD, "")).isEqualTo(204);
                    raceRoutineCases(pool, List.of(session, session, session, session));
                }
                var pending = f.pilot.operatorCases(false, null).cases();
                assertThat(pending).as("round %s", round).hasSize(3);
                assertThat(f.db.sql("select count(*) from pilot_support_case").query(Long.class).single())
                        .as("persisted cases after round %s", round).isEqualTo(3L * round);
                for (var item : pending) f.pilot.reply(OPERATOR, Long.parseLong(item.id()), "Routine case closed.");
                f.clock.now = f.clock.now.plus(1, ChronoUnit.HOURS);
            }
        }
    }

    @Test
    void independentSessionsShareTheSameParticipantQuota() throws Exception {
        try (var f = new Fixture(temp, true); var pool = Executors.newFixedThreadPool(4);
             var a = new HttpSession(f); var b = new HttpSession(f);
             var c = new HttpSession(f); var d = new HttpSession(f)) {
            f.pilot.start(OPERATOR);
            String trader = f.enroll();
            var clients = List.of(a, b, c, d);
            for (var session : clients) assertThat(session.login(trader, PASSWORD, "")).isEqualTo(204);
            var routine = supportCase(PilotRehearsal.Topic.TRADING);
            f.pilot.openCase(trader, routine);
            f.pilot.openCase(trader, routine);
            raceRoutineCases(pool, clients);
            assertThat(f.pilot.ownCases(trader, null).cases()).hasSize(3);
        }
    }

    @Test
    void rejectedTokensCannotConsumeSupportSlots() throws Exception {
        try (var f = new Fixture(temp, true); var session = new HttpSession(f);
             var pool = Executors.newFixedThreadPool(4)) {
            f.pilot.start(OPERATOR);
            String trader = f.enroll();
            var prior = session.csrf();
            assertThat(session.login(trader, PASSWORD, "")).isEqualTo(204);
            var routine = supportCase(PilotRehearsal.Topic.TRADING);
            var body = session.json.writeValueAsString(routine);
            for (String token : List.of("", "invalid", prior.token())) {
                assertThat(session.send("/pilot/support", "application/json", body, null,
                        new SessionApi.Token(prior.header(), token))).isEqualTo(403);
            }
            assertThat(f.pilot.ownCases(trader, null).cases()).isEmpty();
            assertThat(session.json("/pilot/support", routine)).isEqualTo(201);
            assertThat(session.json("/pilot/support", routine)).isEqualTo(201);
            raceRoutineCases(pool, List.of(session, session, session, session));
            assertThat(session.json("/pilot/support", routine)).isEqualTo(409);
            assertThat(f.pilot.ownCases(trader, null).cases()).hasSize(3);
        }
    }

    private static PilotRehearsal.CaseInput supportCase(PilotRehearsal.Topic topic) {
        return new PilotRehearsal.CaseInput(topic, "Synthetic support fixture.");
    }

    private static final class HttpSession implements AutoCloseable {
        private final HttpClient client = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(5)).cookieHandler(new CookieManager(null, CookiePolicy.ACCEPT_ALL)).build();
        private final String base;
        private final JsonMapper json = new JsonMapper();

        HttpSession(Fixture f) {
            base = "http://127.0.0.1:" + f.ctx.getEnvironment().getRequiredProperty("local.server.port") + "/api";
        }

        @Override public void close() { client.close(); }

        HttpResponse<String> get(String path) throws Exception {
            return client.send(HttpRequest.newBuilder(URI.create(base + path)).timeout(Duration.ofSeconds(10)).GET().build(),
                    HttpResponse.BodyHandlers.ofString());
        }

        int login(String username, String password, String code) throws Exception {
            return post("/session/login", "application/x-www-form-urlencoded",
                    "username=" + encode(username) + "&password=" + encode(password) + "&code=" + encode(code), null);
        }

        int json(String path, Object body) throws Exception {
            return json(path, body, null);
        }

        int json(String path, Object body, String key) throws Exception {
            return post(path, "application/json", json.writeValueAsString(body), key);
        }

        private SessionApi.Token csrf() throws Exception {
            var response = get("/session/csrf");
            assertThat(response.statusCode()).isEqualTo(200);
            return json.readValue(response.body(), SessionApi.Token.class);
        }

        private int post(String path, String type, String body, String key) throws Exception {
            return send(path, type, body, key, csrf());
        }

        private int send(String path, String type, String body, String key, SessionApi.Token token) throws Exception {
            var request = HttpRequest.newBuilder(URI.create(base + path)).timeout(Duration.ofSeconds(15))
                    .header("Content-Type", type);
            if (!token.token().isEmpty()) request.header(token.header(), token.token());
            if (key != null) request.header("Idempotency-Key", key);
            var response = client.send(request.POST(HttpRequest.BodyPublishers.ofString(body)).build(),
                    HttpResponse.BodyHandlers.discarding());
            if (response.statusCode() == 429 && (path.equals("/pilot/enroll") || path.equals("/pilot/reset"))) {
                assertThat(response.headers().firstValue("Retry-After")).contains("60");
            }
            return response.statusCode();
        }

        private static String encode(String value) { return URLEncoder.encode(value, StandardCharsets.UTF_8); }
    }

    @Test
    void verifiesEligibilityAcknowledgementsAndConcurrentInviteReplayExactlyOnce() throws Exception {
        try (var f = new Fixture(temp, true)) {
            assertThat(f.snapshot().state()).isEqualTo("NOT_STARTED");
            assertThat(f.snapshot().checks()).isEmpty();
            assertThatThrownBy(() -> f.pilot.invite(OPERATOR)).hasMessageContaining("unavailable");
            f.pilot.start(OPERATOR);
            f.assertHealthy();
            var code = f.pilot.invite(OPERATOR);
            assertThatThrownBy(() -> f.pilot.enroll(input(code.code(), "OTHER", true, true))).hasMessageContaining("Lagos");
            assertThatThrownBy(() -> f.pilot.enroll(input(code.code(), PilotPolicy.TERRITORY, false, true)))
                    .hasMessageContaining("adult");
            assertThatThrownBy(() -> f.pilot.enroll(input(code.code(), PilotPolicy.TERRITORY, true, false)))
                    .hasMessageContaining("Acknowledge");
            var request = input(code.code(), PilotPolicy.TERRITORY, true, true);
            var barrier = new CyclicBarrier(2);
            try (var pool = Executors.newFixedThreadPool(2)) {
                var first = pool.submit(() -> { barrier.await(5, TimeUnit.SECONDS); return f.pilot.enroll(request); });
                var second = pool.submit(() -> { barrier.await(5, TimeUnit.SECONDS); return f.pilot.enroll(request); });
                assertThat(first.get(10, TimeUnit.SECONDS).username()).isEqualTo(code.username());
                assertThat(second.get(10, TimeUnit.SECONDS).username()).isEqualTo(code.username());
            }
            assertThat(f.pilot.board().enrolled()).isEqualTo(1);
            assertThat(f.amount("available/" + code.username())).isEqualTo(1000);
            assertThat(f.amount("issuance")).isEqualTo(-3000);
            assertThat(f.db.sql("select count(*) from credit_journal where reason = 'PILOT_GRANT'")
                    .query(Long.class).single()).isEqualTo(1);
            assertThat(f.db.sql("select count(*) from pilot_invite where octet_length(token_hash) = 32")
                    .query(Long.class).single()).isEqualTo(1);
            assertThat(f.db.sql("select terms_version || ':' || privacy_version from pilot_member")
                    .query(String.class).single()).isEqualTo(PilotPolicy.TERMS + ":" + PilotPolicy.PRIVACY);
            f.assertHealthy();
            assertThat(f.check("Synthetic grants").expected()).isEqualTo(1000);
        }
    }

    @Test
    void enforcesCohortCapAndServerExpiry() {
        try (var f = new Fixture(temp, true)) {
            f.pilot.start(OPERATOR);
            var early = f.pilot.invite(OPERATOR);
            for (int i = 1; i < 20; i++) f.pilot.invite(OPERATOR);
            assertThatThrownBy(() -> f.pilot.invite(OPERATOR)).hasMessageContaining("cap");
            f.clock.now = f.clock.now.plus(25, ChronoUnit.HOURS);
            assertThatThrownBy(() -> f.pilot.enroll(input(early.code(), PilotPolicy.TERRITORY, true, true)))
                    .hasMessageContaining("invalid or unavailable");
            assertThat(f.pilot.board().occupied()).isZero();
            assertThat(f.pilot.invite(OPERATOR).expiresAt().toInstant()).isAfter(f.clock.now);
            f.clock.now = f.clock.now.plus(14, ChronoUnit.DAYS);
            assertThatThrownBy(() -> f.pilot.invite(OPERATOR)).hasMessageContaining("unavailable");
        }
    }

    @Test
    void recoveryRequiresAnOpenVerifiedCaseAndRejectsReplacedOrExpiredCodes() {
        try (var f = new Fixture(temp, true)) {
            f.pilot.start(OPERATOR);
            String trader = f.enroll();
            long id = Long.parseLong(f.pilot.openCase(trader,
                    new PilotRehearsal.CaseInput(PilotRehearsal.Topic.ACCOUNT, "Synthetic recovery request.")));
            assertThatThrownBy(() -> f.pilot.recovery(OPERATOR, id, false)).hasMessageContaining("synthetic account check");
            var replaced = f.pilot.recovery(OPERATOR, id, true);
            var expiring = f.pilot.recovery(OPERATOR, id, true);
            assertThatThrownBy(() -> f.pilot.reset(new PilotRehearsal.ResetInput(replaced.code(), PASSWORD)))
                    .hasMessageContaining("invalid or unavailable");
            f.clock.now = f.clock.now.plus(15, ChronoUnit.MINUTES);
            assertThatThrownBy(() -> f.pilot.reset(new PilotRehearsal.ResetInput(expiring.code(), PASSWORD)))
                    .hasMessageContaining("invalid or unavailable");
            var valid = f.pilot.recovery(OPERATOR, id, true);
            f.pilot.reset(new PilotRehearsal.ResetInput(valid.code(), "synthetic-replacement-passphrase"));
            f.pilot.reply(OPERATOR, id, "Recovered.");
            assertThatThrownBy(() -> f.pilot.recovery(OPERATOR, id, true)).hasMessageContaining("Open account support case");
            assertThat(f.amount("available/" + trader)).isEqualTo(1000);
            assertThat(f.db.sql("select session_revision from pilot_member").query(Long.class).single()).isEqualTo(1);
        }
    }

    @Test
    void pauseBlocksNewTradingWhileCancellationChallengeAndSettlementContinue() {
        try (var f = new Fixture(temp, true)) {
            f.pilot.start(OPERATOR);
            String alice = f.enroll();
            String bob = f.enroll();
            f.assertHealthy();
            assertThatThrownBy(() -> f.trading.execute(TradeCommand.pairs(MARKET, "alice", MINT, "wrong-audience", 1)))
                    .hasMessageContaining("Unknown market");
            assertThatThrownBy(() -> f.trading.execute(TradeCommand.pairs("fictional-award", alice, MINT, "wrong-audience", 1)))
                    .hasMessageContaining("Unknown market");
            f.trading.execute(TradeCommand.pairs(MARKET, alice, MINT, "mint", 1));
            f.trading.execute(TradeCommand.order(MARKET, alice, "ask", YES, SELL, 60, 1));
            f.assertHealthy();
            long order = f.trading.execute(TradeCommand.order(MARKET, bob, "bid", YES, BUY, 70, 2));
            f.assertHealthy();
            assertThat(f.check("Reserved credits vs journal").actual()).isEqualTo(70);
            assertThat(f.check("Market collateral vs journal").actual()).isEqualTo(100);
            f.incidents.pause(OPERATOR, "Synthetic operational drill.");
            assertThatThrownBy(() -> f.trading.execute(TradeCommand.order(MARKET, bob, "new", YES, BUY, 70, 1)))
                    .hasMessageContaining("unavailable");
            assertThat(f.trading.execute(TradeCommand.cancel(MARKET, bob, "cancel", order))).isEqualTo(1);
            assertThat(f.amount("reserved/" + bob)).isZero();
            f.assertHealthy();
            f.clock.now = f.clock.now.plus(14, ChronoUnit.DAYS);
            f.trading.execute(TradeCommand.close(MARKET, "close"));
            int version = f.resolutions.propose(MARKET, "resolver",
                    new Resolutions.ProposalInput(Resolutions.Outcome.YES, Resolutions.Source.PRIMARY,
                            "The fictional bulletin names Northlight.", "The evidence meets the published rule."));
            f.resolutions.publish(MARKET, version, "resolution-reviewer");
            assertThatThrownBy(() -> f.resolutions.challenge(MARKET, version, "alice", "Outside cohort"))
                    .hasMessageContaining("Market not found");
            f.resolutions.challenge(MARKET, version, bob, "Confirm the award category.");
            long challenge = f.db.sql("select id from resolution_challenge").query(Long.class).single();
            f.resolutions.decide(MARKET, version, challenge, "resolution-reviewer",
                    new Resolutions.DecisionInput(false, "The bulletin identifies the best-film winner."));
            f.clock.now = f.clock.now.plus(48, ChronoUnit.HOURS);
            f.resolutions.finalizeOutcome(MARKET, version, "resolution-reviewer");
            f.assertHealthy();
            assertThat(f.settlement.process(MARKET, 1)).isFalse();
            f.assertHealthy();
            assertThat(f.settlement.process(MARKET, 10)).isTrue();
            f.assertHealthy();
            assertThat(f.amount("collateral/" + MARKET)).isZero();
            assertThat(f.amount("available/" + alice)).isEqualTo(960);
            assertThat(f.amount("available/" + bob)).isEqualTo(1040);
            var reads = f.ctx.getBean(ExchangeReadModel.class);
            assertThat(reads.settlements(alice, Long.MAX_VALUE).entries()).singleElement()
                    .satisfies(receipt -> {
                        assertThat(receipt.outcome()).isEqualTo("NO");
                        assertThat(receipt.receivedCredits()).isZero();
                    });
            assertThat(reads.settlements(bob, Long.MAX_VALUE).entries()).singleElement()
                    .satisfies(receipt -> {
                        assertThat(receipt.outcome()).isEqualTo("YES");
                        assertThat(receipt.receivedCredits()).isEqualTo(100L);
                    });
            assertThat(reads.settlements("alice", Long.MAX_VALUE).entries()).isEmpty();
            assertThat(f.db.sql("select sum(balance)::bigint from credit_account").query(Long.class).single()).isZero();
        }
    }

    @Test
    void migrateLegacyReviewAndExcludePilotAlerts() {
        String schema = "pilot_test_" + UUID.randomUUID().toString().replace("-", "");
        var previous = new Fixture(temp, false, schema, "16");
        long id;
        try {
            var now = previous.clock.now.atOffset(ZoneOffset.UTC);
            id = IsolatedSchemas.owner(previous.ctx, schema).sql("""
                    insert into liquidity_alert(market_id, outcome, side, kind, opened_at, acknowledged_at,
                                                acknowledged_by, resolved_at, resolved_by)
                    values ('fictional-final', 'YES', 'BUY', 'WAITING', ?, ?, ?, ?, ?) returning id
                    """).params(now.minusMinutes(8), now.minusMinutes(5), OPERATOR, now, OPERATOR).query(Long.class).single();
        } finally {
            previous.ctx.close();
        }
        try (var f = new Fixture(temp, true, schema)) {
            f.pilot.start(OPERATOR);
            var cases = f.ctx.getBean(LiquidityInvestigations.class);
            var detail = cases.detail(id);
            assertThat(detail.reviews()).extracting(LiquidityInvestigations.Review::action)
                    .containsExactly("ACKNOWLEDGE", "COMPLETE");
            assertThat(detail.incident().status()).isEqualTo("COMPLETED");
            assertThat(detail.incident().classification()).isNull();
            assertThat(detail.incident().evidence()).isNull();
            long excluded = f.db.sql("""
                    insert into liquidity_alert(market_id, outcome, side, kind, opened_at)
                    values (?, 'YES', 'BUY', 'WAITING', ?) returning id
                    """).params(MARKET, f.clock.now.atOffset(ZoneOffset.UTC)).query(Long.class).single();
            assertThatThrownBy(() -> cases.detail(excluded)).isInstanceOf(ResponseStatusException.class);
            assertThatThrownBy(() -> cases.record(excluded, action(0, "ACKNOWLEDGE"), () -> OPERATOR))
                    .isInstanceOf(ResponseStatusException.class);
            var report = f.ctx.getBean(InvestigationReports.class).report(
                    new InvestigationReports.Filter(null, null, null, null, null, null, null, null, null));
            assertThat(report.summary().total()).isOne();
            assertThat(report.summary().missingEvidence()).isOne();
        }
    }

    @Test
    void scoreUnseenSyntheticBooksIncludingSilentMisses() {
        // Test-only challenge labels, fixed before scanning. Never send these to the operator API.
        record Probe(String market, String kind, boolean material) {}
        String sweep = "fictional-final", pull = "fictional-election", worse = "fictional-index", same = "fictional-award";
        var probes = List.of(new Probe(sweep, "SLIPPAGE", true), new Probe(pull, "WITHDRAWAL", true),
                new Probe(worse, "WITHDRAWAL", true), new Probe(same, "WITHDRAWAL", false),
                new Probe(worse, "WAITING", false), new Probe(same, "WAITING", true));
        try (var f = new Fixture(temp, false)) {
            var history = f.ctx.getBean(LiquidityHistory.class);
            var alerts = f.ctx.getBean(LiquidityAlerts.class);
            var cases = f.ctx.getBean(LiquidityInvestigations.class);
            var start = f.clock.now;
            f.trading.execute(TradeCommand.pairs(sweep, "alice", MINT, "pairs", 8));
            f.trading.execute(TradeCommand.order(sweep, "alice", "first", YES, SELL, 30, 1));
            f.trading.execute(TradeCommand.order(sweep, "alice", "rest", YES, SELL, 32, 7));
            f.trading.execute(TradeCommand.order(sweep, "bob", "sweep", YES, BUY, 32, 8));
            for (String market : List.of(pull, worse, same)) {
                long bid = f.trading.execute(TradeCommand.order(market, "bob", "bid", YES, BUY, 35, 7));
                f.trading.execute(TradeCommand.cancel(market, "bob", "pull", bid));
                if (!market.equals(pull)) {
                    // One intentionally parked replacement and one competitive quote awaiting a seller.
                    f.trading.execute(TradeCommand.order(market, "bob", "replace", YES, BUY, market.equals(worse) ? 5 : 35, 7));
                }
            }
            f.clock.now = start.plusSeconds(90);
            history.capture();
            alerts.scan();
            alerts.scan();
            f.clock.now = start.plusSeconds(390);
            history.capture();
            alerts.scan();
            var observed = alerts.board().entries().stream().map(e -> cases.detail(e.id()).incident()).toList();
            int hits = 0, misses = 0, falseAlarms = 0, quiet = 0;
            for (var probe : probes) {
                var matches = observed.stream().filter(e -> e.marketId().equals(probe.market())
                        && e.kind().equals(probe.kind())).toList();
                assertThat(matches).as(probe.toString()).hasSizeLessThanOrEqualTo(1);
                if (matches.isEmpty()) {
                    if (probe.material()) misses++;
                    else quiet++;
                } else {
                    var eligible = probe.kind().equals("WAITING") ? start.plusSeconds(300) : start;
                    assertThat(Duration.between(eligible, matches.getFirst().openedAt()).toSeconds()).isEqualTo(90);
                    if (probe.material()) hits++;
                    else falseAlarms++;
                }
            }
            assertThat(observed).hasSize(hits + falseAlarms);
            assertThat(List.of(hits, misses, falseAlarms, quiet)).containsExactly(2, 2, 1, 1);
        }
    }

    private static Change action(int revision, String action) {
        return new Change(revision, action, null, null, null, null);
    }

    private static Change finding(int revision, String label) {
        return new Change(revision, "FINDING", label, "OPENING", "Compared the opening depth.", null);
    }

    @Test
    void historicalInvestigationSerializesFindingsAndReportsLatestCorrection() throws Exception {
        try (var f = new Fixture(temp, false); var pool = Executors.newFixedThreadPool(2)) {
            var cases = f.ctx.getBean(LiquidityInvestigations.class);
            var reports = f.ctx.getBean(InvestigationReports.class);
            var owner = IsolatedSchemas.owner(f.ctx, f.schema);
            var now = f.clock.now.atOffset(ZoneOffset.UTC);
            owner.sql("""
                    insert into liquidity_alert(market_id, outcome, side, kind, opened_at, cleared_at, reason, evidence)
                    select 'fictional-final', 'YES', 'BUY', 'WAITING', cast(? as timestamptz) - interval '5 minutes',
                           ?, 'RECOVERED', 'Original wait' from generate_series(1, 23)
                    """).params(now, now).update();
            var filter = new InvestigationReports.Filter(now.toLocalDate(), now.toLocalDate(), "foxes", "SPORTS",
                    "WAITING", "Low", "NEW", null, null);
            var page = reports.report(filter);
            assertThat(page.summary().total()).isEqualTo(23);
            assertThat(page.summary().medianAckSeconds()).isNull();
            assertThat(page.entries()).hasSize(20);
            var next = reports.report(new InvestigationReports.Filter(null, null, null, null, null, null,
                    null, null, page.nextBefore()));
            assertThat(next.summary().total()).isEqualTo(23);
            assertThat(next.entries()).hasSize(3).doesNotContainAnyElementsOf(page.entries());
            long id = page.entries().getFirst().id();
            assertThat(cases.detail(id).window().samples()).allMatch(e -> e.description().contains("unavailable"));
            assertThatThrownBy(() -> cases.record(id, action(0, "ACKNOWLEDGE"), () -> "alice"))
                    .isInstanceOf(ResponseStatusException.class);
            f.clock.now = f.clock.now.plusSeconds(10);
            cases.record(id, action(0, "ACKNOWLEDGE"), () -> OPERATOR);
            for (String source : List.of("SAMPLES", "EXECUTIONS")) {
                assertThatThrownBy(() -> cases.record(id, new Change(1, "FINDING", "EXPECTED", source,
                        "Unavailable source", null), () -> OPERATOR)).isInstanceOf(ResponseStatusException.class);
            }
            var tx = new TransactionTemplate(f.ctx.getBean(PlatformTransactionManager.class));
            tx.executeWithoutResult(status -> {
                cases.record(id, finding(1, "INSUFFICIENT"), () -> OPERATOR);
                status.setRollbackOnly();
            });
            assertThat(cases.detail(id).reviews()).hasSize(1);
            var barrier = new CyclicBarrier(2);
            var attempts = List.of("EXPECTED", "FALSE_POSITIVE").stream().map(label -> pool.submit(() -> {
                barrier.await(5, TimeUnit.SECONDS);
                try {
                    cases.record(id, finding(1, label), () -> OPERATOR);
                    return 204;
                } catch (ResponseStatusException stale) {
                    return stale.getStatusCode().value();
                }
            })).toList();
            assertThat(List.of(attempts.getFirst().get(), attempts.getLast().get())).containsExactlyInAnyOrder(204, 409);
            f.clock.now = f.clock.now.plusSeconds(40);
            cases.record(id, action(2, "COMPLETE"), () -> OPERATOR);
            assertThatThrownBy(() -> cases.record(id, new Change(3, "CORRECTION", "DUPLICATE", "GAP",
                    "Same alert", id), () -> OPERATOR)).isInstanceOf(ResponseStatusException.class);
            var correction = new Change(3, "CORRECTION", "DUPLICATE", "OPENING", "Same underlying wait.", id - 1);
            cases.record(id, correction, () -> OPERATOR);
            cases.record(id, correction, () -> OPERATOR);
            var detail = cases.detail(id);
            assertThat(detail.reviews()).hasSize(4).allMatch(r -> r.operatorName().equals(OPERATOR));
            assertThat(detail.incident().clearedAt().toInstant()).isEqualTo(now.toInstant());
            var summary = reports.report(new InvestigationReports.Filter(null, null, "fictional-final", null,
                    null, null, "COMPLETED", "DUPLICATE", null)).summary();
            assertThat(summary.duplicates()).isOne();
            assertThat(summary.medianAckSeconds()).isEqualTo(310);
            assertThat(summary.medianReviewSeconds()).isEqualTo(40);
            assertThat(reports.report(filter).summary().total()).isEqualTo(22);
            assertThatThrownBy(() -> owner.sql("delete from liquidity_review").update()).isInstanceOf(DataAccessException.class);
        }
    }

    @Test
    void preserveWithdrawalEvidenceThroughRestartAndConcurrentOrders() throws Exception {
        String id = "fictional-index";
        String schema = "pilot_test_" + UUID.randomUUID().toString().replace("-", "");
        var initial = new Fixture(temp, false, schema);
        LiquidityAlerts.Entry opened;
        try {
            var alerts = initial.ctx.getBean(LiquidityAlerts.class);
            var trading = initial.trading;
            trading.execute(TradeCommand.pairs(id, "alice", MINT, "pairs", 8));
            long ask = trading.execute(TradeCommand.order(id, "alice", "ask", YES, SELL, 42, 5));
            trading.execute(TradeCommand.order(id, "alice", "other", YES, SELL, 43, 3));
            trading.execute(TradeCommand.cancel(id, "alice", "pull", ask));
            trading.execute(TradeCommand.order(id, "bob", "take", YES, BUY, 43, 1));
            var start = initial.clock.now;
            initial.clock.now = start.plusSeconds(299);
            initial.ctx.getBean(LiquidityHistory.class).capture();
            alerts.scan();
            assertThat(alerts.board().entries()).hasSize(1);
            opened = alerts.board().entries().getFirst();
            assertThat(opened.side()).isEqualTo("BUY");
            assertThat(opened.evidence()).contains("5 shares cancelled", "from 8 to 2");
            assertThat(Duration.between(start, opened.openedAt())).isEqualTo(Duration.ofSeconds(299));
            var cases = initial.ctx.getBean(LiquidityInvestigations.class);
            cases.record(opened.id(), action(0, "ACKNOWLEDGE"), () -> OPERATOR);
            cases.record(opened.id(), finding(1, "CONFIRMED"), () -> OPERATOR);
        } finally {
            initial.ctx.close();
        }
        try (var f = new Fixture(temp, false, schema); var pool = Executors.newSingleThreadExecutor()) {
            var alerts = f.ctx.getBean(LiquidityAlerts.class);
            f.clock.now = f.clock.now.plusMillis(299100);
            alerts.scan();
            var entries = alerts.board().entries();
            assertThat(entries).hasSize(1);
            assertThat(entries.getFirst().id()).isEqualTo(opened.id());
            assertThat(entries.getFirst().acknowledgedAt()).isNotNull();
            assertThat(entries.getFirst().evidence()).isEqualTo(opened.evidence());

            var cases = f.ctx.getBean(LiquidityInvestigations.class);
            assertThat(cases.detail(opened.id()).reviews()).hasSize(2);
            assertThat(cases.detail(opened.id()).window().commands()).extracting(InvestigationEvidence.Event::description)
                    .anyMatch(e -> e.contains("CANCEL SELL")).anyMatch(e -> e.contains("1 filled"));
            // A one-share concurrent bid cannot restore a six-share loss on an eight-share book.
            f.trading.execute(TradeCommand.order(id, "bob", "anchor", YES, BUY, 20, 2));
            long bid = f.trading.execute(TradeCommand.order(id, "bob", "bid", YES, BUY, 20, 6));
            f.trading.execute(TradeCommand.cancel(id, "bob", "pull-bid", bid));
            // Compare identical command pairs with and without a competing repeatable-read scan.
            for (boolean concurrent : List.of(false, true)) {
                long elapsed = 0, scans = 0, investigations = 0;
                for (int i = 0; i < 12; i++) {
                    String key = "round-" + concurrent + "-" + i;
                    f.clock.now = f.clock.now.plusMillis(10);
                    var barrier = new CyclicBarrier(2);
                    var writer = pool.submit(() -> {
                        barrier.await(5, TimeUnit.SECONDS);
                        long start = System.nanoTime();
                        long order = f.trading.execute(TradeCommand.order(id, "bob", key, YES, BUY, 20, 1));
                        f.trading.execute(TradeCommand.cancel(id, "bob", key, order));
                        return System.nanoTime() - start;
                    });
                    barrier.await(5, TimeUnit.SECONDS);
                    long start = System.nanoTime();
                    if (concurrent) {
                        cases.detail(opened.id());
                        investigations += System.nanoTime() - start;
                        start = System.nanoTime();
                        alerts.scan();
                        scans += System.nanoTime() - start;
                    }
                    elapsed += writer.get(10, TimeUnit.SECONDS);
                }
                System.out.printf(Locale.ROOT, "ALERT concurrent=%s pairs=12 mean_pair_ms=%.3f mean_scan_ms=%.3f detail_ms=%.3f%n",
                        concurrent, elapsed / 12e6, scans / 12e6, investigations / 12e6);
            }
            assertThat(alerts.board().entries()).extracting(LiquidityAlerts.Entry::side)
                    .containsExactlyInAnyOrder("BUY", "SELL");
            f.clock.now = f.clock.now.plusSeconds(301);
            alerts.scan();
            assertThat(alerts.board().entries()).allMatch(e -> e.clearedAt() == null);
            f.ctx.getBean(LiquidityHistory.class).capture();
            f.clock.now = f.clock.now.plusSeconds(1);
            alerts.scan();
            assertThat(alerts.board().entries()).allMatch(e -> "RECOVERED".equals(e.reason()));
        }
    }

    @Test
    void distantAndPartiallyExecutedOrdersDoNotRaiseWaitingAlerts() {
        try (var f = new Fixture(temp, false)) {
            String id = "fictional-final";
            f.trading.execute(TradeCommand.pairs(id, "alice", MINT, "mint", 3));
            f.trading.execute(TradeCommand.order(id, "alice", "ask", YES, SELL, 42, 3));
            f.trading.execute(TradeCommand.order(id, "bob", "take", YES, BUY, 42, 1));
            f.trading.execute(TradeCommand.order(id, "bob", "far", YES, BUY, 20, 1));
            var alerts = f.ctx.getBean(LiquidityAlerts.class);
            var history = f.ctx.getBean(LiquidityHistory.class);
            f.clock.now = f.clock.now.plusSeconds(300);
            history.capture();
            alerts.scan();
            assertThat(alerts.board().entries()).isEmpty();
            f.trading.execute(TradeCommand.order(id, "bob", "near", YES, BUY, 39, 1));
            f.clock.now = f.clock.now.plusSeconds(300);
            history.capture();
            alerts.scan();
            assertThat(alerts.board().entries()).singleElement().satisfies(e -> {
                assertThat(e.side()).isEqualTo("BUY");
                assertThat(e.evidence()).contains("300 seconds", "3 credits");
            });
        }
    }

    @Test
    void calibrateSyntheticEpisodesAgainstScriptedIntent() {
        // The four-share sweep and split pull are material. The repriced bid is replenished.
        try (var f = new Fixture(temp, false)) {
            var history = f.ctx.getBean(LiquidityHistory.class);
            var alerts = f.ctx.getBean(LiquidityAlerts.class);
            assertThat(alerts.enabled()).isFalse();
            var start = f.clock.now;
            String large = "fictional-final", small = "fictional-award";
            String replaced = "fictional-index", split = "fictional-election";
            for (String id : java.util.List.of(large, small)) {
                int count = id.equals(large) ? 5 : 4;
                f.trading.execute(TradeCommand.pairs(id, "alice", MINT, "mint-" + id, count));
                f.trading.execute(TradeCommand.order(id, "alice", "best-" + id, YES, SELL, 39, count - 3));
                f.trading.execute(TradeCommand.order(id, "alice", "next-" + id, YES, SELL, 44, 3));
                f.trading.execute(TradeCommand.order(id, "bob", "take-" + id, YES, BUY, 44, count));
            }
            long bid = f.trading.execute(TradeCommand.order(replaced, "bob", "quote", YES, BUY, 20, 5));
            f.trading.execute(TradeCommand.cancel(replaced, "bob", "reprice", bid));
            f.trading.execute(TradeCommand.order(replaced, "bob", "park", YES, BUY, 21, 5));
            long two = f.trading.execute(TradeCommand.order(split, "bob", "bid2", YES, BUY, 20, 2));
            long three = f.trading.execute(TradeCommand.order(split, "bob", "bid3", YES, BUY, 20, 3));
            f.trading.execute(TradeCommand.cancel(split, "bob", "cancel2", two));
            f.trading.execute(TradeCommand.cancel(split, "bob", "cancel3", three));
            f.trading.execute(TradeCommand.order(large, "bob", "urgent", YES, BUY, 40, 1));
            history.capture();
            alerts.scan();
            alerts.scan();
            var first = alerts.board().entries();
            assertThat(first).extracting(LiquidityAlerts.Entry::kind).containsExactly("SLIPPAGE", "SLIPPAGE", "WITHDRAWAL");
            assertThat(first).allMatch(e -> e.openedAt().toInstant().equals(start));
            assertThat(first.subList(0, 2)).extracting(LiquidityAlerts.Entry::evidence)
                    .allMatch(e -> e.contains("15 adverse credits"));
            assertThat(first.getLast().question()).contains("island election");
            assertThat(first.getLast().evidence()).contains("5 shares cancelled", "from 5 to 0");
            assertThat(first.getLast().side()).isEqualTo("SELL");
            long id = first.getFirst().id();
            var cases = f.ctx.getBean(LiquidityInvestigations.class);
            assertThatThrownBy(() -> cases.record(id, action(0, "COMPLETE"), () -> OPERATOR))
                    .isInstanceOf(org.springframework.web.server.ResponseStatusException.class);
            cases.record(id, action(0, "ACKNOWLEDGE"), () -> OPERATOR);
            f.clock.now = start.plusSeconds(1);
            cases.record(id, action(0, "ACKNOWLEDGE"), () -> OPERATOR);
            assertThatThrownBy(() -> cases.record(id, action(1, "COMPLETE"), () -> OPERATOR))
                    .isInstanceOf(ResponseStatusException.class);
            cases.record(id, finding(1, "CONFIRMED"), () -> OPERATOR);
            cases.record(id, action(2, "COMPLETE"), () -> OPERATOR);
            cases.record(id, action(2, "COMPLETE"), () -> OPERATOR);
            assertThat(cases.detail(id).incident().clearedAt()).isNull();
            alerts.scan();
            assertThat(alerts.board().entries()).hasSize(3);
            assertThat(alerts.board().entries().getLast().acknowledgedAt().toInstant()).isEqualTo(start);

            f.clock.now = start.plusSeconds(300);
            history.capture();
            alerts.scan();
            assertThat(alerts.board().entries().stream().filter(e -> e.clearedAt() == null))
                    .extracting(LiquidityAlerts.Entry::kind).containsExactly("WAITING", "WAITING");
            assertThat(alerts.board().entries().stream().filter(e -> e.clearedAt() != null))
                    .extracting(LiquidityAlerts.Entry::reason).containsExactly("RECOVERED", "RECOVERED", "RECOVERED");
            f.clock.now = start.plusSeconds(600);
            history.capture();
            alerts.scan();
            var shortages = alerts.board().entries().stream().filter(e -> e.kind().equals("SHORTAGE")).toList();
            assertThat(shortages).hasSize(4).allMatch(e -> e.outcome().equals("YES")
                    && e.openedAt().toInstant().equals(start.plusSeconds(600)));
            f.clock.now = start.plusSeconds(1000);
            // A no-op cancellation must not establish the depth baseline for a later withdrawal.
            assertThat(f.trading.execute(TradeCommand.cancel(split, "bob", "already-gone", two))).isZero();
            long next = f.trading.execute(TradeCommand.order(split, "bob", "again", YES, BUY, 19, 5));
            f.trading.execute(TradeCommand.cancel(split, "bob", "again-cancel", next));
            alerts.scan();
            assertThat(alerts.board().entries()).hasSize(9);
            history.capture();
            f.clock.now = start.plusSeconds(1001);
            alerts.scan();
            assertThat(alerts.board().entries()).hasSize(10);
            assertThat(alerts.board().entries().stream().filter(e -> e.kind().equals("WITHDRAWAL")))
                    .allMatch(e -> e.evidence().contains("from 5 to 0"));
            f.clock.now = start.plusSeconds(1301);
            history.capture();
            alerts.scan();
            long repeat = f.trading.execute(TradeCommand.order(split, "bob", "repeat", YES, BUY, 19, 5));
            f.trading.execute(TradeCommand.cancel(split, "bob", "repeat-cancel", repeat));
            f.clock.now = start.plusSeconds(1302);
            alerts.scan();
            assertThat(alerts.board().entries()).hasSize(11);
            assertThat(alerts.board().entries().stream().filter(e -> e.kind().equals("WITHDRAWAL")))
                    .extracting(LiquidityAlerts.Entry::reason).containsExactlyInAnyOrder(null, "RECOVERED", "RECOVERED");
            f.clock.now = Instant.parse("2100-01-01T00:00:01Z");
            alerts.scan();
            assertThat(alerts.board().entries()).allMatch(e -> e.clearedAt() != null)
                    .anyMatch(e -> "CLOSED".equals(e.reason()));
        }
    }

    @Test
    void trialComparesBriefWithdrawalWithFiveMinuteSamplesAndSuppressesRepeats() {
        try (var f = new Fixture(temp, false)) {
            var history = f.ctx.getBean(LiquidityHistory.class);
            var execution = f.ctx.getBean(ExecutionQuality.class);
            String id = "fictional-award";
            var trial = new LiquidityAlertTrial(f.ctx, id, YES, BUY);
            var now = f.clock.now;
            f.trading.execute(TradeCommand.pairs(id, "alice", MINT, "stock", 5));
            long ask = f.trading.execute(TradeCommand.order(id, "alice", "ask", YES, SELL, 44, 5));
            history.capture();
            assertThat(trial.evaluate(now.atOffset(ZoneOffset.UTC))).isEmpty();
            f.clock.now = now.plusSeconds(60);
            var pull = TradeCommand.cancel(id, "alice", "pull", ask);
            assertThat(f.trading.execute(pull)).isEqualTo(5);
            assertThat(f.trading.execute(pull)).isEqualTo(5);
            f.clock.now = now.plusSeconds(120);
            long replacement = f.trading.execute(TradeCommand.order(id, "alice", "replace", YES, SELL, 44, 5));
            f.clock.now = now.plusSeconds(300);
            history.capture();
            assertThat(history.history(id, YES).samples()).extracting(LiquidityHistory.Sample::askShares)
                    .containsExactly(5L, 5L);
            assertThat(execution.inspect(id, YES, BUY, 44, 5).gaps())
                    .isEqualTo(new ExecutionQuality.Gaps(1, 1, 1, 60000L));
            var at = f.clock.now.atOffset(ZoneOffset.UTC);
            assertThat(trial.evaluate(at)).containsExactly(LiquidityAlertTrial.Candidate.WITHDRAWAL);
            assertThat(trial.evaluate(at)).isEmpty();
            assertThat(trial.evaluate(at.minusSeconds(1))).isEmpty();
            assertThat(new LiquidityAlertTrial(f.ctx, id, YES, SELL).evaluate(at)).isEmpty();
            assertThat(new LiquidityAlertTrial(f.ctx, MARKET, YES, BUY).evaluate(at)).isEmpty();
            f.clock.now = now.plusSeconds(310);
            assertThat(trial.evaluate(f.clock.now.atOffset(ZoneOffset.UTC))).isEmpty();
            f.clock.now = now.plusSeconds(360); // The event at 60 is outside the open lower bound.
            assertThat(trial.evaluate(f.clock.now.atOffset(ZoneOffset.UTC))).isEmpty();
            f.clock.now = now.plusSeconds(361);
            f.trading.execute(TradeCommand.cancel(id, "alice", "again", replacement));
            assertThat(trial.evaluate(f.clock.now.atOffset(ZoneOffset.UTC)))
                    .containsExactly(LiquidityAlertTrial.Candidate.WITHDRAWAL);
        }
    }

    @Test
    void trialSeparatesSlippageFromLongWaitsAndRequiresFreshShortageEvidence() {
        try (var f = new Fixture(temp, false)) {
            var history = f.ctx.getBean(LiquidityHistory.class);
            String id = "fictional-final";
            var trial = new LiquidityAlertTrial(f.ctx, id, YES, BUY);
            var start = f.clock.now;
            f.trading.execute(TradeCommand.pairs(id, "alice", MINT, "stock", 5));
            f.trading.execute(TradeCommand.order(id, "alice", "low", YES, SELL, 39, 2));
            f.trading.execute(TradeCommand.order(id, "alice", "high", YES, SELL, 44, 3));
            f.trading.execute(TradeCommand.order(id, "bob", "sweep", YES, BUY, 44, 5));
            f.trading.execute(TradeCommand.order(id, "bob", "rest", YES, BUY, 20, 1));
            assertThat(trial.evaluate(start.atOffset(ZoneOffset.UTC))).isEmpty();
            f.clock.now = start.plusSeconds(1);
            history.capture();
            assertThat(trial.evaluate(f.clock.now.atOffset(ZoneOffset.UTC)))
                    .containsExactly(LiquidityAlertTrial.Candidate.SLIPPAGE);
            f.clock.now = start.plusSeconds(299);
            assertThat(trial.evaluate(f.clock.now.atOffset(ZoneOffset.UTC))).isEmpty();
            f.clock.now = start.plusSeconds(300);
            history.capture();
            assertThat(trial.evaluate(f.clock.now.atOffset(ZoneOffset.UTC)))
                    .containsExactly(LiquidityAlertTrial.Candidate.WAITING);
            f.clock.now = start.plusSeconds(601); // No observation in bucket two.
            assertThat(new LiquidityAlertTrial(f.ctx, id, YES, BUY).evaluate(f.clock.now.atOffset(ZoneOffset.UTC))).isEmpty();
            for (int slot : List.of(3, 4)) {
                f.clock.now = start.plusSeconds(300L * slot);
                history.capture();
                assertThat(trial.evaluate(f.clock.now.atOffset(ZoneOffset.UTC))).isEmpty();
            }
            f.clock.now = start.plusSeconds(1500);
            history.capture();
            assertThat(trial.evaluate(f.clock.now.atOffset(ZoneOffset.UTC)))
                    .containsExactly(LiquidityAlertTrial.Candidate.SHORTAGE);
            f.clock.now = Instant.parse("2100-01-01T00:00:00Z");
            history.capture();
            assertThat(new LiquidityAlertTrial(f.ctx, id, YES, BUY).evaluate(f.clock.now.atOffset(ZoneOffset.UTC))).isEmpty();
        }
    }

    @Test
    void executionQualityTracksSweepsLaterFillsAndSubSampleGaps() {
        try (var f = new Fixture(temp, false)) {
            String id = "fictional-award";
            var api = f.ctx.getBean(ExecutionQuality.class);
            f.trading.execute(TradeCommand.pairs(id, "alice", MINT, "stock", 8));
            f.trading.execute(TradeCommand.order(id, "alice", "low", YES, SELL, 50, 2));
            long high = f.trading.execute(TradeCommand.order(id, "alice", "high", YES, SELL, 55, 4));
            var limited = api.inspect(id, YES, BUY, 54, 5).quote();
            assertThat(limited.available()).isEqualTo(2);
            assertThat(limited.fill()).isEqualTo(2);
            assertThat(limited.next()).isEqualTo(55);
            var sweep = api.inspect(id, YES, BUY, 55, 5).quote();
            assertThat(sweep.available()).isEqualTo(6);
            assertThat(sweep.fill()).isEqualTo(5);
            assertThat(sweep.credits()).isEqualTo(265);
            assertThat(sweep.average()).isEqualByComparingTo("53");
            assertThat(sweep.slippage()).isEqualByComparingTo("3");
            assertThat(sweep.last()).isEqualTo(55);
            assertThat(sweep.next()).isEqualTo(55);
            f.trading.execute(TradeCommand.cancel(id, "alice", "withdraw", high));
            f.clock.now = f.clock.now.plusSeconds(60);
            f.trading.execute(TradeCommand.order(id, "alice", "restore", YES, SELL, 55, 4));
            var buy = TradeCommand.order(id, "bob", "buy", YES, BUY, 55, 7);
            var seq = f.trading.execute(buy);
            assertThat(f.trading.execute(buy)).isEqualTo(seq);
            var after = api.inspect(id, YES, BUY, 55, 5);
            assertThat(after.gaps()).isEqualTo(new ExecutionQuality.Gaps(2, 1, 1, 60000L));
            assertThat(after.quote().best()).isNull();
            assertThat(after.quality().immediatePartial()).isOne();
            assertThat(after.quality().completed()).isZero();
            f.trading.execute(TradeCommand.order(id, "alice", "finish", YES, SELL, 55, 1));
            var quality = api.inspect(id, YES, BUY, 55, 5).quality();
            assertThat(quality.orders()).isOne();
            assertThat(quality.completed()).isOne();
            assertThat(quality.immediateShares()).isEqualTo(6);
            assertThat(quality.multiPriceOrders()).isOne();
            assertThat(quality.expectedPrice()).isEqualByComparingTo("53.333");
            assertThat(quality.actualPrice()).isEqualByComparingTo(quality.expectedPrice());
            assertThat(quality.slippage()).isEqualByComparingTo("3.333");
            assertThat(api.inspect(id, YES, SELL, 1, 1).quality().cancelled()).isOne();
            f.clock.now = Instant.parse("2100-01-01T00:00:00Z");
            assertThat(api.inspect(id, YES, BUY, 55, 5).quote()).isNull();
            assertThat(api.inspect(id, YES, BUY, 55, 5).quality()).isEqualTo(quality);
        }
    }

    @Test
    void executionQualityUsesDescendingBidsAndIsolatesOutcomesAndScope() {
        try (var f = new Fixture(temp, false)) {
            var api = f.ctx.getBean(ExecutionQuality.class);
            String id = "fictional-final";
            var no = TradeCommand.Outcome.NO;
            f.trading.execute(TradeCommand.pairs(id, "alice", MINT, "stock", 5));
            f.trading.execute(TradeCommand.order(id, "bob", "low", no, BUY, 40, 3));
            f.trading.execute(TradeCommand.order(id, "bob", "high", no, BUY, 60, 2));
            assertThat(api.inspect(id, YES, SELL, 1, 1_000_000).quote().fill()).isZero();
            assertThat(api.inspect(id, no, SELL, 61, 3).quote().average()).isNull();
            assertThat(api.inspect(id, no, SELL, 60, 3).quote().fill()).isEqualTo(2);
            var quote = api.inspect(id, no, SELL, 40, 5).quote();
            assertThat(quote.best()).isEqualTo(60);
            assertThat(quote.next()).isNull();
            assertThat(quote.credits()).isEqualTo(240);
            assertThat(quote.average()).isEqualByComparingTo("48");
            f.trading.execute(TradeCommand.order(id, "alice", "sale", no, SELL, 40, 5));
            var quality = api.inspect(id, no, SELL, 40, 5).quality();
            assertThat(quality.immediateFull()).isOne();
            assertThat(quality.slippage()).isEqualByComparingTo("12");
            assertThat(quality.actualPrice()).isEqualByComparingTo(quote.average());
            assertThat(api.inspect(id, no, BUY, 99, 5).quality().completed()).isEqualTo(2);
            f.db.sql("""
                    insert into market(id, category, question, closes_at, publication_state)
                    values ('draft-quality', 'SPORTS', 'Draft', now() + interval '1 day', 'DRAFT')
                    """).update();
            for (var market : List.of(MARKET, "draft-quality", "missing")) {
                assertThatThrownBy(() -> api.inspect(market, YES, BUY, 50, 5))
                        .isInstanceOfSatisfying(ResponseStatusException.class, e -> assertThat(e.getStatusCode().value()).isEqualTo(404));
            }
            for (int limit : List.of(0, 100)) {
                assertThatThrownBy(() -> api.inspect(id, YES, BUY, limit, 1)).isInstanceOf(ResponseStatusException.class);
            }
            for (long size : List.of(0L, 1000001L)) {
                assertThatThrownBy(() -> api.inspect(id, YES, BUY, 1, size)).isInstanceOf(ResponseStatusException.class);
            }
        }
    }

    @Test
    void sampledHealthDistinguishesPersistentDepthAndMissesBetweenSlotDisruptions() {
        try (var f = new Fixture(temp, false)) {
            var history = f.ctx.getBean(LiquidityHistory.class);
            String id = "fictional-award";
            var start = f.clock.now;
            f.trading.execute(TradeCommand.pairs(id, "alice", MINT, "stock", 6));
            f.trading.execute(TradeCommand.order(id, "alice", "ask", YES, SELL, 52, 5));
            long bid = f.trading.execute(TradeCommand.order(id, "bob", "bid", YES, BUY, 48, 5));
            history.capture();
            // An entire minute without a bid occurs between two observations.
            f.clock.now = start.plusSeconds(60);
            f.trading.execute(TradeCommand.cancel(id, "bob", "pull", bid));
            f.clock.now = start.plusSeconds(120);
            f.trading.execute(TradeCommand.order(id, "bob", "replace", YES, BUY, 48, 5));
            for (int slot = 1; slot <= 2; slot++) {
                f.clock.now = start.plusSeconds(300L * slot);
                history.capture();
            }
            assertThat(history.history(id, YES).health().state()).isEqualTo(LiquidityHealth.State.HEALTHY);
            assertThat(history.history(id, TradeCommand.Outcome.NO).health().state()).isEqualTo(LiquidityHealth.State.EMPTY);
            long take = f.trading.execute(TradeCommand.order(id, "bob", "take", YES, BUY, 52, 5));
            assertThat(f.db.sql("select remaining from trade_order where market_id = :id and sequence = :seq")
                    .param("id", id).param("seq", take).query(Long.class).single()).isZero();
            for (int slot = 3; slot <= 5; slot++) {
                f.clock.now = start.plusSeconds(300L * slot);
                history.capture();
            }
            assertThat(history.history(id, YES).health().state()).isEqualTo(LiquidityHealth.State.ONE_SIDED);
            f.trading.execute(TradeCommand.order(id, "alice", "thin", YES, SELL, 52, 1));
            for (int slot = 6; slot <= 8; slot++) {
                f.clock.now = start.plusSeconds(300L * slot);
                history.capture();
            }
            assertThat(history.history(id, YES).health().state()).isEqualTo(LiquidityHealth.State.LOW);
            long partial = f.trading.execute(TradeCommand.order(id, "bob", "partial", YES, BUY, 52, 5));
            assertThat(f.db.sql("select remaining from trade_order where market_id = :id and sequence = :seq")
                    .param("id", id).param("seq", partial).query(Long.class).single()).isEqualTo(4L);
            f.clock.now = Instant.parse("2100-01-01T00:00:00Z");
            assertThat(history.history(id, YES).health().state()).isEqualTo(LiquidityHealth.State.CLOSED);
        }
    }

    @Test
    void liquidityHistoryKeepsFirstObservationGapsAndBoundedScope() {
        try (var f = new Fixture(temp, false)) {
            var history = f.ctx.getBean(LiquidityHistory.class);
            String id = "fictional-award";
            var start = f.clock.now;
            f.db.sql("""
                    insert into market(id, category, question, closes_at, publication_state)
                    values ('draft-history', 'SPORTS', 'Draft', now() + interval '1 day', 'DRAFT')
                    """).update();
            f.trading.execute(TradeCommand.pairs(id, "alice", MINT, "inventory", 5));
            long ask = f.trading.execute(TradeCommand.order(id, "alice", "ask", YES, SELL, 54, 3));
            f.trading.execute(TradeCommand.order(id, "bob", "bid", YES, BUY, 40, 1));
            history.capture();
            assertThat(f.db.sql("select count(*) from liquidity_sample where market_id in ('draft-history', :pilot)")
                    .param("pilot", MARKET).query(Long.class).single()).isZero();
            assertThat(history.history(MARKET, YES).samples()).isEmpty();
            assertThat(history.history(id, TradeCommand.Outcome.NO).samples()).singleElement()
                    .satisfies(s -> assertThat(s.bid()).isNull());
            f.clock.now = start.plusSeconds(30);
            f.trading.execute(TradeCommand.order(id, "bob", "take", YES, BUY, 60, 2));
            history.capture();
            assertThat(history.history(id, YES).samples()).singleElement().satisfies(s -> {
                assertThat(s.bid()).isEqualTo(40);
                assertThat(s.ask()).isEqualTo(54);
                assertThat(s.askShares()).isEqualTo(3);
                assertThat(s.matchedShares()).isZero();
            });
            f.clock.now = start.plusSeconds(300);
            history.capture();
            f.trading.execute(TradeCommand.cancel(id, "alice", "cancel", ask));
            f.clock.now = start.plusSeconds(900);
            history.capture();
            var restarted = new LiquidityHistory(f.clock, f.db, f.ctx.getBean(LiquidityDashboard.class),
                    f.ctx.getBean(PlatformTransactionManager.class));
            var rows = restarted.history(id, YES).samples();
            assertThat(rows).extracting(s -> s.observedAt().toInstant())
                    .containsExactly(start, start.plusSeconds(300), start.plusSeconds(900));
            assertThat(rows.get(1).matchedShares()).isEqualTo(2);
            assertThat(rows.get(1).filledOrders()).isEqualTo(2);
            assertThat(rows.get(2).cancelled()).isOne();
            assertThat(rows.get(2).ask()).isNull();
            f.clock.now = start.plusSeconds(86400);
            history.capture();
            assertThat(history.history(id, YES).samples()).hasSize(3);
            f.clock.now = start;
            history.capture();
            assertThat(history.history(id, YES).samples()).isEmpty();
            f.clock.now = Instant.parse("2100-01-01T00:00:00Z");
            history.capture();
            assertThat(history.history(id, YES).samples()).singleElement().satisfies(s -> {
                assertThat(s.closed()).isTrue();
                assertThat(s.bid()).isNull();
                assertThat(s.bidShares()).isZero();
            });
        }
    }

    @Test
    void expiredRetryRollsBackAcrossCancellationAndCutoff() {
        try (var f = new Fixture(temp, false)) {
            var history = f.ctx.getBean(LiquidityHistory.class);
            String id = "fictional-award";
            var cutoff = Instant.parse("2100-01-01T00:00:00Z");
            f.clock.now = cutoff.minusSeconds(60);
            long order = f.trading.execute(TradeCommand.order(id, "bob", "bid", YES, BUY, 40, 5));
            var reads = new java.util.concurrent.atomic.AtomicInteger();
            var result = SamplingCapture.run(f.clock, f.clock.now, true, () -> {
                if (reads.incrementAndGet() == 2) {
                    f.trading.execute(TradeCommand.cancel(id, "bob", "cancel", order));
                    f.clock.now = cutoff.minusSeconds(1);
                }
                return history.snapshot();
            }, (snapshot, guard) -> history.persist(snapshot, () -> {
                if (reads.get() == 1) throw new RuntimeException(new java.sql.SQLException("injected", "40001"));
                assertThat(snapshot.observedAt().toInstant()).isEqualTo(cutoff.minusSeconds(1));
                f.clock.now = cutoff;
                guard.run();
            }));
            assertThat(result.retries()).isOne();
            assertThat(result.committed()).isFalse();
            assertThat(f.db.sql("select count(*) from liquidity_sample").query(Long.class).single()).isZero();
            f.trading.execute(TradeCommand.close(id, "close"));
            history.capture();
            assertThat(history.history(id, YES).samples()).singleElement().satisfies(sample -> {
                assertThat(sample.closed()).isTrue();
                assertThat(sample.cancelled()).isOne();
                assertThat(sample.bidShares()).isZero();
            });
            com.projectforecast.TradingScenario.assertInvariants(f.db);
        }
    }

    @Test
    void prolongedSamplingContentionAndFailedScanPreserveEpisodes() {
        try (var f = new Fixture(temp, false); var worker = Executors.newSingleThreadExecutor()) {
            var history = f.ctx.getBean(LiquidityHistory.class);
            var alerts = new LiquidityAlerts(f.db, history, f.clock, f.ctx.getBean(PlatformTransactionManager.class),
                    true, true, 5, 3, 5);
            var health = new LiquiditySamplingHealth(f.clock, true, true);
            var sampler = new LiquiditySampler(history, alerts, health, f.clock);
            String id = "fictional-award";
            long bid = f.trading.execute(TradeCommand.order(id, "bob", "bid", YES, BUY, 40, 5));
            f.trading.execute(TradeCommand.cancel(id, "bob", "cancel", bid));
            sampler.sample(f.clock.now);
            assertThat(alerts.board().entries()).hasSize(1);
            var watermark = alerts.board().checkedAt();
            f.clock.now = f.clock.now.plusSeconds(300);
            inTransaction(f, () -> {
                f.db.sql("select id from market where id=? for update").param(id).query(String.class).single();
                try {
                    worker.submit(() -> sampler.sample(f.clock.now)).get(10, TimeUnit.SECONDS);
                } catch (Exception failure) {
                    throw new AssertionError(failure);
                }
            });
            assertThat(health.report().state()).isEqualTo(LiquiditySamplingHealth.State.GAP);
            assertThat(health.report().latest().failure()).isEqualTo(SamplingCapture.Failure.LOCK_TIMEOUT);
            assertThat(health.report().latest().written()).isZero();
            assertThat(alerts.board().checkedAt()).isEqualTo(watermark);
            assertThat(history.history(id, YES).samples()).hasSize(1);

            var owner = IsolatedSchemas.owner(f.ctx, f.schema);
            owner.sql("alter table liquidity_scan add constraint reject_scan check (checked_at is null) not valid").update();
            f.clock.now = f.clock.now.plusSeconds(300);
            sampler.sample(f.clock.now);
            assertThat(health.report().state()).isEqualTo(LiquiditySamplingHealth.State.RECOVERING);
            assertThat(alerts.board().checkedAt()).isEqualTo(watermark);
            assertThat(alerts.board().entries()).allMatch(a -> a.clearedAt() == null);
            owner.sql("alter table liquidity_scan drop constraint reject_scan").update();
            var last = health.report().lastSuccess();
            f.clock.now = f.clock.now.plusSeconds(1);
            sampler.sample(f.clock.now);
            assertThat(health.report().latest().written()).isZero();
            assertThat(health.report().lastSuccess()).isEqualTo(last);
            assertThat(history.history(id, YES).samples()).hasSize(2);
            assertThat(alerts.board().entries()).allMatch(a -> a.clearedAt() != null);
            com.projectforecast.TradingScenario.assertInvariants(f.db);
        }
    }

    @Test
    void failedLiquidityCaptureRollsBackBothSidesAndCanRetry() {
        try (var f = new Fixture(temp, false)) {
            var owner = IsolatedSchemas.owner(f.ctx, f.schema);
            var history = f.ctx.getBean(LiquidityHistory.class);
            owner.sql("alter table liquidity_sample add constraint fail_second check (outcome <> 'NO')").update();
            assertThatThrownBy(history::capture).isInstanceOf(DataAccessException.class);
            assertThat(f.db.sql("select count(*) from liquidity_sample").query(Long.class).single()).isZero();
            owner.sql("alter table liquidity_sample drop constraint fail_second").update();
            history.capture();
            assertThat(history.history("fictional-award", YES).samples()).hasSize(1);
        }
    }

    @Test
    void dashboardSerializesReadersWithoutBlockingTrading() throws Exception {
        try (var f = new Fixture(temp, false); var pool = Executors.newFixedThreadPool(2)) {
            var ready = new CountDownLatch(1);
            var resume = new CountDownLatch(1);
            var full = f.ctx.getBean(MarketLiquidity.class);
            var before = full.snapshot();
            var paused = new MarketLiquidity(f.db, f.clock) {
                @Override
                Map<String, Map<String, Book>> books(java.time.OffsetDateTime observed) {
                    ready.countDown();
                    try {
                        assertThat(resume.await(10, TimeUnit.SECONDS)).isTrue();
                    } catch (InterruptedException ex) {
                        Thread.currentThread().interrupt();
                        throw new AssertionError(ex);
                    }
                    return super.books(observed);
                }
            };
            var dashboard = new LiquidityDashboard(f.db, f.clock, paused,
                    f.ctx.getBean(PlatformTransactionManager.class));
            var first = pool.submit(dashboard::snapshot);
            try {
                assertThat(ready.await(10, TimeUnit.SECONDS)).isTrue();
                f.trading.execute(TradeCommand.order("fictional-award", "alice", "bid", YES, BUY, 43, 2));
                var second = pool.submit(dashboard::read);
                resume.countDown();
                assertThat(first.get(10, TimeUnit.SECONDS)).isEqualTo(before);
                var refreshed = second.get(10, TimeUnit.SECONDS);
                assertThat(refreshed.misses()).isOne();
                assertThat(refreshed.snapshot()).isEqualTo(full.snapshot()).isNotEqualTo(before);
                assertThat(dashboard.read().misses()).isZero();
            } finally {
                resume.countDown();
            }
        }
    }

    @Test
    void dashboardRetriesAbortedReadOnceAndNeverReturnsStaleData() {
        try (var f = new Fixture(temp, false)) {
            var full = f.ctx.getBean(MarketLiquidity.class);
            var failing = new MarketLiquidity(f.db, f.clock) {
                int failures;
                @Override
                Map<String, Map<String, Book>> books(java.time.OffsetDateTime observed) {
                    if (failures > 0) {
                        failures--;
                        f.db.sql("select 1 / 0").query(Integer.class).single();
                    }
                    return super.books(observed);
                }
            };
            var dashboard = new LiquidityDashboard(f.db, f.clock, failing,
                    f.ctx.getBean(PlatformTransactionManager.class));
            var initial = dashboard.snapshot();
            f.trading.execute(TradeCommand.order("fictional-award", "alice", "bid", YES, BUY, 40, 1));
            failing.failures = 1;
            assertThat(dashboard.snapshot()).isEqualTo(full.snapshot()).isNotEqualTo(initial);
            assertThat(dashboard.read().misses()).isPositive();
            failing.failures = 2;
            assertThatThrownBy(dashboard::snapshot).isInstanceOf(DataAccessException.class);
            assertThat(dashboard.read().misses()).isPositive();
            assertThat(dashboard.snapshot()).isEqualTo(full.snapshot());
        }
    }

    @Test
    void marketLiquidityCountsEachFillOnceAndKeepsCancelledPartialExecutions() {
        try (var f = new Fixture(temp, false)) {
            var report = f.ctx.getBean(LiquidityDashboard.class);
            String id = "fictional-award";
            f.db.sql("""
                    insert into market(id, category, question, closes_at, publication_state)
                    values ('draft-report', 'SPORTS', 'Draft', now() + interval '1 day', 'DRAFT')
                    """).update();
            var initial = report.snapshot();
            assertThat(initial.markets()).extracting(m -> m.activity().id())
                    .contains(id, "fictional-final").doesNotContain("draft-report", MARKET);
            assertThat(initial.markets()).allSatisfy(m -> {
                assertThat(m.activity().accepted()).isZero();
                assertThat(m.activity().medianSeconds()).isNull();
                assertThat(m.activity().meanSeconds()).isNull();
                assertThat(m.books()).isEmpty();
            });

            f.db.sql("update market set publication_state = 'REVIEWED' where id = 'draft-report'").update();
            assertThat(report.read().misses()).isZero();
            f.db.sql("update market set publication_state = 'OPEN' where id = 'draft-report'").update();
            var published = report.read();
            assertThat(published.misses()).isOne();
            assertThat(published.snapshot()).isEqualTo(f.ctx.getBean(MarketLiquidity.class).snapshot());

            f.trading.execute(TradeCommand.pairs(id, "alice", MINT, "inventory", 5));
            f.trading.execute(TradeCommand.order(id, "alice", "low", YES, SELL, 54, 2));
            long ask = f.trading.execute(TradeCommand.order(id, "alice", "high", YES, SELL, 59, 3));
            var oneSided = report.snapshot().markets().stream().filter(m -> m.activity().id().equals(id)).findFirst().orElseThrow();
            assertThat(oneSided.books().get("YES")).isEqualTo(new MarketLiquidity.Book(id, "YES", null, 54, 0, 5));
            f.clock.now = f.clock.now.plusSeconds(30);
            var sweep = TradeCommand.order(id, "bob", "sweep", YES, BUY, 60, 4);
            assertThat(f.trading.execute(sweep)).isEqualTo(f.trading.execute(sweep));
            f.trading.execute(TradeCommand.order(id, "bob", "bid", YES, BUY, 40, 2));
            f.trading.execute(TradeCommand.order(id, "bob", "other", TradeCommand.Outcome.NO, BUY, 35, 1));
            var live = report.snapshot().markets().stream().filter(m -> m.activity().id().equals(id)).findFirst().orElseThrow();
            assertThat(live.books().get("YES")).isEqualTo(new MarketLiquidity.Book(id, "YES", 40, 59, 2, 1));
            assertThat(live.books().get("NO")).isEqualTo(new MarketLiquidity.Book(id, "NO", 35, null, 1, 0));
            assertThat(live.activity().openOrders()).isEqualTo(3);

            f.trading.execute(TradeCommand.cancel(id, "alice", "cancel", ask));
            var view = report.snapshot();
            var row = view.markets().stream().filter(m -> m.activity().id().equals(id)).findFirst().orElseThrow();
            assertThat(row.activity()).isEqualTo(new MarketLiquidity.Activity(id, "ENTERTAINMENT",
                    "Will Blue Horizon win the fictional film award?", false, 5, 2, 2, 1, 2, 1, 2, 4, 20.0, 30.0));
            assertThat(row.books().get("YES").ask()).isNull();
            assertThat(view.markets()).filteredOn(m -> !m.activity().id().equals(id))
                    .allSatisfy(m -> assertThat(m.activity().matchedShares()).isZero());
            f.clock.now = Instant.parse("2100-01-01T00:00:00Z");
            var closed = report.snapshot().markets().stream().filter(m -> m.activity().id().equals(id)).findFirst().orElseThrow();
            assertThat(closed.activity().closed()).isTrue();
            assertThat(closed.books()).isEmpty();
            assertThat(closed.activity().matchedShares()).isEqualTo(4);
        }
    }

    @Test
    void measuresDistinctTradingParticipantsAndSupportAcrossTheRehearsalWindow() {
        try (var f = new Fixture(temp, true)) {
            assertThat(f.metrics().state()).isEqualTo("NOT_STARTED");
            assertThat(f.metrics().trading()).isNull();
            f.pilot.start(OPERATOR);
            var start = f.clock.now;
            assertThat(f.metrics().trading()).isEqualTo(new PilotMetrics.Trading(0, 0, 0, null, 0, 0, 0, 0, 0, 0));
            assertThat(f.metrics().support()).isEqualTo(new PilotMetrics.Support(0, 0, 0, null));
            String maker = f.enroll();
            String taker = f.enroll();
            String later = f.enroll();
            f.enroll(); // enrolled, but never submits an order
            f.pilot.invite(OPERATOR); // unredeemed invite must not count

            // Real fill in an unrelated fictional market must not be included.
            f.trading.execute(TradeCommand.pairs("fictional-award", "alice", MINT, "fixture-mint", 1));
            f.trading.execute(TradeCommand.order("fictional-award", "alice", "fixture-ask", YES, SELL, 60, 1));
            f.trading.execute(TradeCommand.order("fictional-award", "bob", "fixture-bid", YES, BUY, 60, 1));
            assertThat(f.metrics().trading()).isEqualTo(new PilotMetrics.Trading(4, 0, 0, null, 0, 0, 0, 0, 0, 0));

            f.trading.execute(TradeCommand.pairs(MARKET, maker, MINT, "mint", 4));
            f.clock.now = start.plusSeconds(10);
            long ask = f.trading.execute(TradeCommand.order(MARKET, maker, "ask", YES, SELL, 60, 4));
            f.clock.now = start.plusSeconds(20);
            long early = f.trading.execute(TradeCommand.order(MARKET, later, "unfilled", YES, BUY, 10, 1));
            f.trading.execute(TradeCommand.cancel(MARKET, later, "cancel-early", early));
            assertThat(f.metrics().trading()).isEqualTo(new PilotMetrics.Trading(4, 2, 0, null, 2, 1, 0, 1, 0, 0));
            f.clock.now = start.plusSeconds(30);
            var first = TradeCommand.order(MARKET, taker, "first", YES, BUY, 70, 1);
            assertThat(f.trading.execute(first)).isEqualTo(f.trading.execute(first));
            assertThat(f.metrics().trading()).isEqualTo(new PilotMetrics.Trading(4, 3, 2, 10.0, 3, 1, 1, 1, 1, 1));
            f.clock.now = start.plusSeconds(50);
            f.trading.execute(TradeCommand.order(MARKET, taker, "again", YES, BUY, 70, 1));
            f.clock.now = start.plusSeconds(70);
            f.trading.execute(TradeCommand.order(MARKET, later, "late", YES, BUY, 70, 1));
            f.trading.execute(TradeCommand.cancel(MARKET, maker, "cancel-partial", ask));
            var expected = new PilotMetrics.Trading(4, 3, 3, 20.0, 5, 0, 3, 2, 3, 3);
            assertThat(f.ctx.getBean(MarketLiquidity.class).snapshot().markets())
                    .noneMatch(m -> m.activity().id().equals(MARKET));
            assertThat(f.metrics().trading()).isEqualTo(expected);
            assertThat(f.metrics().startsAt().toInstant()).isEqualTo(start);
            assertThat(f.metrics().observedAt().toInstant()).isEqualTo(f.clock.now);

            var input = new PilotRehearsal.CaseInput(PilotRehearsal.Topic.TRADING, "Synthetic metric fixture.");
            long caseOne = Long.parseLong(f.pilot.openCase(maker, input));
            long caseTwo = Long.parseLong(f.pilot.openCase(taker, input));
            assertThat(f.metrics().support()).isEqualTo(new PilotMetrics.Support(2, 2, 0, null));
            f.clock.now = start.plusSeconds(80);
            f.pilot.reply(OPERATOR, caseOne, "Synthetic answer.");
            assertThat(f.metrics().support()).isEqualTo(new PilotMetrics.Support(2, 1, 1, 10.0));
            f.clock.now = start.plusSeconds(100);
            f.pilot.reply(OPERATOR, caseTwo, "Synthetic answer.");
            assertThat(f.metrics().support()).isEqualTo(new PilotMetrics.Support(2, 0, 2, 20.0));

            f.incidents.pause(OPERATOR, "Synthetic metrics drill.");
            assertThat(f.metrics().trading()).isEqualTo(expected);
            f.clock.now = start.plus(14, ChronoUnit.DAYS);
            assertThat(f.metrics().endsAt().toInstant()).isEqualTo(f.clock.now);
            f.trading.execute(TradeCommand.close(MARKET, "end"));
            assertThat(f.metrics().trading()).isEqualTo(expected);
            long afterEnd = Long.parseLong(f.pilot.openCase(later, input));
            f.pilot.openCase(later, input);
            f.clock.now = f.clock.now.plusSeconds(40);
            f.pilot.reply(OPERATOR, afterEnd, "Post-window reply.");
            assertThat(f.metrics().support()).isEqualTo(new PilotMetrics.Support(4, 1, 3, 30.0));
            assertThat(f.metrics().trading()).isEqualTo(expected);
            f.assertHealthy();
        }
    }

    @Test
    void independentResumptionRejectsLegacyStaleExpiredAndRejectedRequests() {
        try (var f = new Fixture(temp, true)) {
            f.pilot.start(OPERATOR);
            // A pre-V10 paused window has no incident. Never manufacture approval or reopen it.
            f.db.sql("update pilot_rehearsal set paused = true where singleton").update();
            assertThat(f.incidents.board().paused()).isTrue();
            assertThat(f.incidents.board().incident()).isNull();
            assertThatThrownBy(() -> f.incidents.request(OPERATOR, 1, "No incident")).hasMessageContaining("current paused incident");
            assertThatThrownBy(() -> f.incidents.pause(OPERATOR, " ")).hasMessageContaining("synthetic reason");
            assertThatThrownBy(() -> f.incidents.pause(REVIEWER, "Unauthorised pause")).hasMessageContaining("staff role");
            f.incidents.pause(OPERATOR, "Recorded legacy pause.");
            long incident = f.incidents.board().incident().id();
            assertThatThrownBy(() -> f.incidents.request(REVIEWER, incident, "Unauthorised request")).hasMessageContaining("staff role");
            f.incidents.request(OPERATOR, incident, "Investigation complete.");
            long first = f.incidents.board().requests().getFirst().id();
            assertThatThrownBy(() -> f.incidents.request(OPERATOR, incident, "Duplicate request")).hasMessageContaining("already pending");
            assertThatThrownBy(() -> f.incidents.decide(OPERATOR, first, true, "Self approval")).hasMessageContaining("staff role");
            f.incidents.decide(REVIEWER, first, false, "More evidence needed.");
            assertThat(f.incidents.board().requests().getFirst().approved()).isFalse();
            assertThat(f.incidents.board().paused()).isTrue();
            f.incidents.request(OPERATOR, incident, "Additional evidence.");
            long second = f.incidents.board().requests().getFirst().id();
            f.clock.now = f.clock.now.plus(24, ChronoUnit.HOURS);
            assertThatThrownBy(() -> f.incidents.decide(REVIEWER, second, true, "Too late")).hasMessageContaining("expired");
            f.incidents.request(OPERATOR, incident, "Fresh evidence.");
            long third = f.incidents.board().requests().getFirst().id();
            f.incidents.pause(OPERATOR, "New incident supersedes request.");
            assertThatThrownBy(() -> f.incidents.decide(REVIEWER, third, true, "Old incident")).hasMessageContaining("current paused incident");
            long current = f.incidents.board().incident().id();
            assertThat(current).isNotEqualTo(incident);
            f.incidents.request(OPERATOR, current, "New incident investigated.");
            long last = f.incidents.board().requests().getFirst().id();
            f.clock.now = f.clock.now.plus(14, ChronoUnit.DAYS);
            assertThatThrownBy(() -> f.incidents.decide(REVIEWER, last, true, "Window ended")).hasMessageContaining("active rehearsal window");
            assertThat(f.incidents.board().paused()).isTrue();
            assertThat(f.db.sql("select count(*) from pilot_resume_request").query(Long.class).single()).isEqualTo(4);
            assertThat(f.db.sql("select count(*) from pilot_resume_decision").query(Long.class).single()).isEqualTo(1);
            assertThatThrownBy(() -> f.db.sql("update pilot_pause_incident set reason = 'rewritten'").update()).isInstanceOf(DataAccessException.class);
            assertThatThrownBy(() -> f.db.sql("delete from pilot_resume_request").update()).isInstanceOf(DataAccessException.class);
            assertThatThrownBy(() -> f.db.sql("update pilot_resume_decision set approved = true").update()).isInstanceOf(DataAccessException.class);
        }
    }

    @Test
    void approvalRechecksIntegrityAndConcurrentApprovalResumesExactlyOnce() throws Exception {
        try (var f = new Fixture(temp, true)) {
            f.pilot.start(OPERATOR);
            String trader = f.enroll();
            f.incidents.pause(OPERATOR, "Investigate test discrepancy.");
            f.incidents.request(OPERATOR, f.incidents.board().incident().id(), "Test verification request.");
            long request = f.incidents.board().requests().getFirst().id();
            f.db.sql("update credit_account set balance = 999 where id = :id").param("id", "available/" + trader).update();
            assertThatThrownBy(() -> f.incidents.decide(REVIEWER, request, true, "Attempt while unbalanced"))
                    .hasMessageContaining("Credit integrity must reconcile");
            assertThat(f.incidents.board().paused()).isTrue();
            assertThat(f.incidents.board().requests().getFirst().approved()).isNull();
            // Restore only the deliberately corrupted disposable fixture.
            f.db.sql("update credit_account set balance = 1000 where id = :id").param("id", "available/" + trader).update();
            var barrier = new CyclicBarrier(2);
            try (var pool = Executors.newFixedThreadPool(2)) {
                java.util.concurrent.Callable<Boolean> approve = () -> {
                    barrier.await(5, TimeUnit.SECONDS);
                    try { f.incidents.decide(REVIEWER, request, true, "Independently reconciled."); return true; }
                    catch (ResponseStatusException | ConcurrencyFailureException conflict) { return false; }
                };
                var one = pool.submit(approve);
                var two = pool.submit(approve);
                assertThat(java.util.List.of(one.get(10, TimeUnit.SECONDS), two.get(10, TimeUnit.SECONDS))).containsExactlyInAnyOrder(true, false);
            }
            assertThat(f.incidents.board().paused()).isFalse();
            var decision = f.incidents.board().requests().getFirst();
            assertThat(decision.approved()).isTrue();
            assertThat(decision.reviewer()).isEqualTo(REVIEWER);
            assertThat(decision.checkedAt()).isNotNull();
            assertThat(f.db.sql("select count(*) from pilot_audit where action = 'RESUME' and actor = :reviewer")
                    .param("reviewer", REVIEWER).query(Long.class).single()).isEqualTo(1);
            assertThatThrownBy(() -> f.incidents.decide(REVIEWER, request, true, "Replay")).isInstanceOf(ResponseStatusException.class);
            f.trading.execute(TradeCommand.order(MARKET, trader, "post-review-order", YES, BUY, 60, 1));
            assertThat(f.amount("reserved/" + trader)).isEqualTo(60);
            f.assertHealthy();
        }
    }

    @Test
    void detectsOffsettingAccountErrorsMissingGrantAndMissingAccount() {
        try (var f = new Fixture(temp, true)) {
            f.pilot.start(OPERATOR);
            String one = f.enroll();
            String two = f.enroll();
            // An unrelated fixture balance is outside this dashboard's audience.
            f.db.sql("update credit_account set balance = 2 where id = 'available/alice'").update();
            f.assertHealthy();
            f.db.sql("update credit_account set balance = balance + 1 where id = :id").param("id", "available/" + one).update();
            f.db.sql("update credit_account set balance = balance - 1 where id = :id").param("id", "available/" + two).update();
            var available = f.check("Available credits vs journal");
            assertThat(available.expected()).isEqualTo(2000);
            assertThat(available.actual()).isEqualTo(2000);
            assertThat(available.discrepancies()).isEqualTo(2);
            assertThat(f.check("Cohort credit conservation").discrepancies()).isZero();
            IsolatedSchemas.owner(f.ctx, f.schema).sql("delete from credit_account where id = :id").param("id", "reserved/" + one).update();
            assertThat(f.check("Reserved credits vs journal").discrepancies()).isEqualTo(1);
            assertThat(f.check("Buy reserve mismatches").actual()).isEqualTo(1);

            // Create an incomplete synthetic enrollment in this isolated schema, without rewriting the journal.
            var invite = f.pilot.invite(OPERATOR);
            f.db.sql("insert into trader(id, eligible) values (:id, true)").param("id", invite.username()).update();
            f.db.sql("""
                    insert into pilot_member(trader_id, invite_hash, territory, synthetic_adult, terms_version, privacy_version, accepted_at)
                    select username, token_hash, 'NG-LA', true, :terms, :privacy, issued_at from pilot_invite where username = :id
                    """).param("id", invite.username()).param("terms", PilotPolicy.TERMS).param("privacy", PilotPolicy.PRIVACY).update();
            var grants = f.check("Synthetic grants");
            assertThat(grants.expected()).isEqualTo(3000);
            assertThat(grants.actual()).isEqualTo(2000);
            assertThat(grants.discrepancies()).isEqualTo(1);
        }
    }

    @Test
    void detectsReserveAndCollateralErrorsAndBlockedPartialSettlement() {
        try (var f = new Fixture(temp, true)) {
            f.pilot.start(OPERATOR);
            String trader = f.enroll();
            f.trading.execute(TradeCommand.pairs(MARKET, trader, MINT, "mint", 1));
            long buy = f.trading.execute(TradeCommand.order(MARKET, trader, "bid", YES, BUY, 40, 1));
            f.assertHealthy();
            f.db.sql("update credit_account set balance = 39 where id = :id").param("id", "reserved/" + trader).update();
            assertThat(f.check("Buy reserve mismatches").actual()).isEqualTo(1);
            f.db.sql("update credit_account set balance = 40 where id = :id").param("id", "reserved/" + trader).update();
            f.trading.execute(TradeCommand.cancel(MARKET, trader, "cancel-buy", buy));
            f.db.sql("update credit_account set balance = 99 where id = :id").param("id", "collateral/" + MARKET).update();
            assertThat(f.check("Collateral backing mismatches").actual()).isEqualTo(1);
            f.db.sql("update credit_account set balance = 100 where id = :id").param("id", "collateral/" + MARKET).update();
            long sell = f.trading.execute(TradeCommand.order(MARKET, trader, "ask", YES, SELL, 60, 1));
            f.assertHealthy();
            // Deliberate test-only corruption of the stored share reserve without changing total shares.
            f.db.sql("update position set reserved = 0, available = 1 where trader_id = :trader and outcome = 'YES' and market_id = :market")
                    .param("trader", trader).param("market", MARKET).update();
            assertThat(f.check("Sell share reserve mismatches").actual()).isEqualTo(1);
            f.db.sql("update position set reserved = 1, available = 0 where trader_id = :trader and outcome = 'YES' and market_id = :market")
                    .param("trader", trader).param("market", MARKET).update();
            f.trading.execute(TradeCommand.cancel(MARKET, trader, "cancel", sell));
            f.clock.now = f.clock.now.plus(14, ChronoUnit.DAYS);
            f.trading.execute(TradeCommand.close(MARKET, "close"));
            int version = f.resolutions.propose(MARKET, "resolver", new Resolutions.ProposalInput(
                    Resolutions.Outcome.VOID, Resolutions.Source.PRIMARY, "The fictional award was cancelled.", "Published VOID rule applies."));
            f.resolutions.publish(MARKET, version, "resolution-reviewer");
            f.clock.now = f.clock.now.plus(48, ChronoUnit.HOURS);
            f.resolutions.finalizeOutcome(MARKET, version, "resolution-reviewer");
            assertThat(f.settlement.process(MARKET, 1)).isFalse();
            f.assertHealthy();
            assertThat(f.check("Market collateral vs journal").actual()).isEqualTo(50);
            f.db.sql("update credit_account set balance = 49 where id = :id").param("id", "collateral/" + MARKET).update();
            assertThat(f.check("Collateral backing mismatches").actual()).isEqualTo(1);
            assertThat(f.settlement.process(MARKET, 1)).isFalse();
            assertThat(f.check("Blocked settlements").actual()).isEqualTo(1);
            assertThat(f.amount("collateral/" + MARKET)).isEqualTo(49);
        }
    }

    private static PilotRehearsal.EnrollInput input(String code, String region, boolean adult, boolean accept) {
        return new PilotRehearsal.EnrollInput(code, PASSWORD, region, adult, PilotPolicy.TERMS, PilotPolicy.PRIVACY,
                accept, accept);
    }

    private static final class Fixture implements AutoCloseable {
        final String schema;
        final MutableClock clock = new MutableClock();
        final ConfigurableApplicationContext ctx;
        final JdbcClient db;
        final PilotRehearsal pilot;
        final PilotIncidents incidents;
        final TradingEngine trading;
        final Resolutions resolutions;
        final Settlement settlement;

        Fixture(Path path, boolean enabled) {
            this(path, enabled, "pilot_test_" + UUID.randomUUID().toString().replace("-", ""));
        }

        Fixture(Path path, boolean enabled, String schema) {
            this(path, enabled, schema, "latest");
        }

        Fixture(Path path, boolean enabled, String schema, String migrationTarget) {
            this.schema = schema;
            ctx = new SpringApplicationBuilder(ForecastApplication.class).profiles("local-web")
                    .initializers(app -> ((GenericApplicationContext) app).registerBean(
                            "pilotTestClock", Clock.class, () -> clock, definition -> definition.setPrimary(true)))
                    .run("--spring.flyway.schemas=" + schema, "--spring.datasource.hikari.schema=" + schema,
                            "--spring.flyway.target=" + migrationTarget,
                            "--forecast.accounts-file=" + path.resolve("accounts.properties"),
                            "--server.port=0", "--forecast.liquidity-sampling=false", "--forecast.cutoff-delay=PT1H", "--forecast.settlement-delay=PT1H",
                            "--spring.main.banner-mode=off", "--logging.level.root=ERROR",
                            "--forecast.pilot-rehearsal=" + enabled);
            db = ctx.getBean(JdbcClient.class);
            pilot = ctx.getBean(PilotRehearsal.class);
            incidents = ctx.getBean(PilotIncidents.class);
            trading = ctx.getBean(TradingEngine.class);
            resolutions = ctx.getBean(Resolutions.class);
            settlement = ctx.getBean(Settlement.class);
        }

        String enroll() {
            return pilot.enroll(input(pilot.invite(OPERATOR).code(), PilotPolicy.TERRITORY, true, true)).username();
        }

        long amount(String id) {
            return db.sql("select balance from credit_account where id = :id").param("id", id).query(Long.class).single();
        }

        PilotReconciliation.Snapshot snapshot() {
            return ctx.getBean(PilotReconciliation.class).snapshot();
        }

        PilotMetrics.Snapshot metrics() {
            return ctx.getBean(PilotMetrics.class).snapshot();
        }

        PilotReconciliation.Check check(String label) {
            return snapshot().checks().stream().filter(check -> check.label().equals(label)).findFirst().orElseThrow();
        }

        void assertHealthy() {
            var snapshot = snapshot();
            assertThat(snapshot.state()).isEqualTo("AVAILABLE");
            assertThat(snapshot.checkedAt()).isNotNull();
            assertThat(snapshot.checks()).hasSize(9).allSatisfy(check -> {
                assertThat(check.discrepancies()).as(check.label()).isZero();
                assertThat(check.actual()).as(check.label()).isEqualTo(check.expected());
            });
        }

        @Override public void close() {
            IsolatedSchemas.close(ctx, schema);
        }
    }

    private static final class MutableClock extends Clock {
        volatile Instant now = Instant.parse("2026-12-03T12:00:00Z");
        @Override public ZoneId getZone() { return ZoneOffset.UTC; }
        @Override public Clock withZone(ZoneId zone) { return Clock.fixed(now, zone); }
        @Override public Instant instant() { return now; }
    }
}
