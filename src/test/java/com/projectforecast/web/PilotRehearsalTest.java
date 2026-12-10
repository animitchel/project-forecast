package com.projectforecast.web;

import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.UUID;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import com.projectforecast.ForecastApplication;
import com.projectforecast.PilotPolicy;
import com.projectforecast.Settlement;
import com.projectforecast.TradeCommand;
import com.projectforecast.TradingEngine;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.support.GenericApplicationContext;
import org.springframework.jdbc.core.simple.JdbcClient;

import static com.projectforecast.TradeCommand.Operation.MINT;
import static com.projectforecast.TradeCommand.Outcome.YES;
import static com.projectforecast.TradeCommand.Side.BUY;
import static com.projectforecast.TradeCommand.Side.SELL;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PilotRehearsalTest {
    private static final String OPERATOR = "pilot-operator";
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
        }
    }

    @Test
    void verifiesEligibilityAcknowledgementsAndConcurrentInviteReplayExactlyOnce() throws Exception {
        try (var f = new Fixture(temp, true)) {
            assertThatThrownBy(() -> f.pilot.invite(OPERATOR)).hasMessageContaining("unavailable");
            f.pilot.start(OPERATOR);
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
            assertThatThrownBy(() -> f.trading.execute(TradeCommand.pairs(MARKET, "alice", MINT, "wrong-audience", 1)))
                    .hasMessageContaining("Unknown market");
            assertThatThrownBy(() -> f.trading.execute(TradeCommand.pairs("fictional-award", alice, MINT, "wrong-audience", 1)))
                    .hasMessageContaining("Unknown market");
            f.trading.execute(TradeCommand.pairs(MARKET, alice, MINT, "mint", 1));
            f.trading.execute(TradeCommand.order(MARKET, alice, "ask", YES, SELL, 60, 1));
            long order = f.trading.execute(TradeCommand.order(MARKET, bob, "bid", YES, BUY, 70, 2));
            f.pilot.pause(OPERATOR, true);
            assertThatThrownBy(() -> f.trading.execute(TradeCommand.order(MARKET, bob, "new", YES, BUY, 70, 1)))
                    .hasMessageContaining("unavailable");
            assertThat(f.trading.execute(TradeCommand.cancel(MARKET, bob, "cancel", order))).isEqualTo(1);
            assertThat(f.amount("reserved/" + bob)).isZero();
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
            assertThat(f.settlement.process(MARKET, 10)).isTrue();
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

    private static PilotRehearsal.EnrollInput input(String code, String region, boolean adult, boolean accept) {
        return new PilotRehearsal.EnrollInput(code, PASSWORD, region, adult, PilotPolicy.TERMS, PilotPolicy.PRIVACY,
                accept, accept);
    }

    private static final class Fixture implements AutoCloseable {
        final String schema = "pilot_test_" + UUID.randomUUID().toString().replace("-", "");
        final MutableClock clock = new MutableClock();
        final ConfigurableApplicationContext ctx;
        final JdbcClient db;
        final PilotRehearsal pilot;
        final TradingEngine trading;
        final Resolutions resolutions;
        final Settlement settlement;

        Fixture(Path path, boolean enabled) {
            ctx = new SpringApplicationBuilder(ForecastApplication.class).profiles("local-web")
                    .initializers(app -> ((GenericApplicationContext) app).registerBean(
                            "pilotTestClock", Clock.class, () -> clock, definition -> definition.setPrimary(true)))
                    .run("--spring.flyway.schemas=" + schema, "--spring.datasource.hikari.schema=" + schema,
                            "--forecast.accounts-file=" + path.resolve("accounts.properties"),
                            "--server.port=0", "--forecast.cutoff-delay=PT1H", "--forecast.settlement-delay=PT1H",
                            "--spring.main.banner-mode=off", "--logging.level.root=ERROR",
                            "--forecast.pilot-rehearsal=" + enabled);
            db = ctx.getBean(JdbcClient.class);
            pilot = ctx.getBean(PilotRehearsal.class);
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

        @Override public void close() {
            try (ctx) { db.sql("drop schema " + schema + " cascade").update(); }
        }
    }

    private static final class MutableClock extends Clock {
        volatile Instant now = Instant.parse("2026-12-03T12:00:00Z");
        @Override public ZoneId getZone() { return ZoneOffset.UTC; }
        @Override public Clock withZone(ZoneId zone) { return Clock.fixed(now, zone); }
        @Override public Instant instant() { return now; }
    }
}
