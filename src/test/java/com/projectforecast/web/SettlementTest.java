package com.projectforecast.web;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import com.projectforecast.ForecastApplication;
import com.projectforecast.IsolatedSchemas;
import com.projectforecast.Settlement;
import com.projectforecast.TradeCommand;
import com.projectforecast.TradingEngine;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.support.GenericApplicationContext;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.simple.JdbcClient;

import static com.projectforecast.TradeCommand.Operation.MINT;
import static com.projectforecast.TradeCommand.Outcome.YES;
import static com.projectforecast.TradeCommand.Side.BUY;
import static com.projectforecast.TradeCommand.Side.SELL;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class SettlementTest {
    private static final String MARKET = "resolution-harbour";
    private static final String RESOLVER = "resolver";
    private static final String REVIEWER = "resolution-reviewer";
    private static final Instant CUTOFF = Instant.parse("2100-01-01T00:00:00Z");
    @TempDir Path credentials;

    @ParameterizedTest
    @CsvSource({"YES,960,1040,1", "NO,1060,940,1", "VOID,1010,990,2"})
    void settlementConservesCollateralAcrossRestartAndReplay(Resolutions.Outcome outcome,
            long alice, long bob, int postings) throws Exception {
        try (var fixture = new Fixture(credentials)) {
            fixture.tradeAndClose();
            assertThat(fixture.receipts("alice").entries()).isEmpty();
            fixture.approve(outcome);
            var pending = fixture.receipts("bob").entries().getFirst();
            assertThat(pending.status()).isEqualTo("PENDING");
            assertThat(pending.receivedCredits()).isNull();
            assertThat(pending.redeemedAt()).isNull();
            assertThat(pending.plannedCredits()).isEqualTo(bob - 940);
            assertThat(fixture.settlement.process(MARKET, 1)).isFalse();
            assertThat(fixture.receipts("alice").entries().getFirst().status()).isEqualTo("REDEEMED");
            assertThat(fixture.receipts("bob").entries()).containsExactly(pending);
            assertThat(fixture.count("settlement_redemption")).isEqualTo(1);
            if (outcome == Resolutions.Outcome.VOID && "1".equals(System.getenv("FORECAST_RESTORE_DRILL"))) {
                fixture.restoreDrill();
            }
            fixture.restart();
            try (var pool = Executors.newFixedThreadPool(2)) {
                var one = pool.submit(() -> fixture.settlement.process(MARKET, 1));
                var two = pool.submit(() -> fixture.settlement.process(MARKET, 1));
                assertThat(List.of(one.get(10, TimeUnit.SECONDS), two.get(10, TimeUnit.SECONDS)))
                        .containsExactlyInAnyOrder(true, false);
            }
            assertThat(fixture.settlement.process(MARKET, 10)).isFalse();
            assertThat(fixture.status()).isEqualTo("SETTLED");
            assertThat(fixture.balance("available/alice")).isEqualTo(alice);
            assertThat(fixture.balance("available/bob")).isEqualTo(bob);
            assertThat(fixture.balance("collateral/" + MARKET)).isZero();
            assertThat(fixture.count("settlement_redemption")).isEqualTo(2);
            assertThat(fixture.db.sql("select count(*) from credit_journal where reason = 'SETTLEMENT'")
                    .query(Long.class).single()).isEqualTo(postings);
            assertThat(fixture.db.sql("select count(*) from position where available <> 0 or reserved <> 0")
                    .query(Long.class).single()).isZero();
            var aliceReceipts = fixture.receipts("alice").entries();
            var bobReceipts = fixture.receipts("bob").entries();
            assertThat(aliceReceipts).hasSize(1);
            assertThat(bobReceipts).hasSize(1);
            var a = aliceReceipts.getFirst();
            var b = bobReceipts.getFirst();
            assertThat(a.outcome()).isEqualTo("NO");
            assertThat(b.outcome()).isEqualTo("YES");
            assertThat(a.receivedCredits()).isEqualTo(alice - 960);
            assertThat(b.receivedCredits()).isEqualTo(bob - 940);
            for (var receipt : List.of(a, b)) {
                assertThat(receipt.finalOutcome()).isEqualTo(outcome.name());
                assertThat(receipt.version()).isEqualTo(1);
                assertThat(receipt.quantity()).isEqualTo(1);
                assertThat(receipt.status()).isEqualTo("REDEEMED");
                assertThat(receipt.redeemedAt()).isNotNull();
                assertThat(receipt.receivedCredits()).isEqualTo(receipt.plannedCredits());
            }
            assertThat(fixture.receipts("maintenance").entries()).isEmpty();
            fixture.assertLedger();
        }
    }

    @Test
    void pendingAndUpheldChallengesRequireIndependentReviewAndFreshWindow() {
        try (var fixture = new Fixture(credentials)) {
            fixture.tradeAndClose();
            var service = fixture.service;
            int first = service.propose(MARKET, RESOLVER, primary(Resolutions.Outcome.YES));
            assertThat(service.traderView(MARKET, "alice").proposals()).isEmpty();
            assertThatThrownBy(() -> service.publish(MARKET, first, RESOLVER)).hasMessageContaining("cannot decide");
            service.publish(MARKET, first, REVIEWER);
            fixture.db.sql("insert into trader(id, eligible) values ('observer', true)").update();
            assertThat(service.traderView(MARKET, "observer").canChallenge()).isTrue();
            assertThatThrownBy(() -> service.challenge(MARKET, first, "maintenance", "Ineligible"))
                    .hasMessageContaining("Only eligible traders");
            service.challenge(MARKET, first, "alice", "Review the reference reading.");
            long challenge = fixture.db.sql("select id from resolution_challenge").query(Long.class).single();
            assertThatThrownBy(() -> service.challenge(MARKET, first, "alice", "Duplicate")).hasMessageContaining("already");
            fixture.clock.now = CUTOFF.plus(48, ChronoUnit.HOURS);
            assertThatThrownBy(() -> service.challenge(MARKET, first, "bob", "Late")).hasMessageContaining("outside");
            assertThatThrownBy(() -> service.finalizeOutcome(MARKET, first, REVIEWER)).hasMessageContaining("Pending");
            service.decide(MARKET, first, challenge, REVIEWER, new Resolutions.DecisionInput(true, "The source was revised."));
            assertThatThrownBy(() -> service.finalizeOutcome(MARKET, first, REVIEWER)).hasMessageContaining("upheld");
            int second = service.propose(MARKET, RESOLVER, primary(Resolutions.Outcome.NO));
            service.publish(MARKET, second, REVIEWER);
            assertThat(service.traderView(MARKET, "alice").proposals()).hasSize(2);
            assertThatThrownBy(() -> service.finalizeOutcome(MARKET, first, REVIEWER)).hasMessageContaining("no longer current");
            fixture.clock.now = CUTOFF.plus(96, ChronoUnit.HOURS).minusSeconds(1);
            assertThatThrownBy(() -> service.finalizeOutcome(MARKET, second, REVIEWER)).hasMessageContaining("window must end");
            fixture.clock.now = fixture.clock.now.plusSeconds(1);
            service.finalizeOutcome(MARKET, second, REVIEWER);
            assertThat(fixture.settlement.process(MARKET, 2)).isTrue();
            fixture.assertLedger();
        }
    }

    @Test
    void preservesLegacyMarketsAndEnforcesEvidenceDeadlineAndStaffConflict() {
        try (var fixture = new Fixture(credentials)) {
            var service = fixture.service;
            assertThatThrownBy(() -> service.propose(MARKET, RESOLVER, primary(Resolutions.Outcome.YES)))
                    .hasMessageContaining("cutoff job");
            fixture.tradeAndClose();
            fixture.engine.execute(TradeCommand.close("fictional-final", "legacy-close"));
            assertThat(service.traderView("fictional-final", "alice").terms()).isNull();
            assertThatThrownBy(() -> service.propose("fictional-final", RESOLVER, primary(Resolutions.Outcome.YES)))
                    .hasMessageContaining("published resolution terms");
            var fallback = new Resolutions.ProposalInput(Resolutions.Outcome.NO, Resolutions.Source.FALLBACK,
                    "Mirror bulletin reads 119.", "Primary did not issue by the evidence deadline.");
            assertThatThrownBy(() -> service.propose(MARKET, RESOLVER, fallback)).hasMessageContaining("evidence deadline");
            fixture.clock.now = CUTOFF.plus(24, ChronoUnit.HOURS);
            int version = service.propose(MARKET, RESOLVER, fallback);
            fixture.db.sql("insert into trader(id, eligible) values ('resolution-reviewer', true)").update();
            fixture.db.sql("""
                    insert into position(market_id, trader_id, outcome, available)
                    values ('resolution-harbour', 'resolution-reviewer', 'YES', 1)
                    """).update();
            assertThatThrownBy(() -> service.publish(MARKET, version, REVIEWER)).hasMessageContaining("cannot decide");
            var badNoSource = new Resolutions.ProposalInput(Resolutions.Outcome.YES, Resolutions.Source.NONE,
                    "Neither source is available.", "No verified result.");
            assertThatThrownBy(() -> service.propose(MARKET, RESOLVER, badNoSource)).hasMessageContaining("only support VOID");
        }
    }

    @Test
    void failureAfterLedgerWriteRollsBackCreditAndPositionTogether() {
        try (var fixture = new Fixture(credentials)) {
            fixture.tradeAndClose();
            fixture.approve(Resolutions.Outcome.VOID);
            var owner = IsolatedSchemas.owner(fixture.context, fixture.schema);
            owner.sql("""
                    create function interrupt_redemption() returns trigger language plpgsql as $$
                    begin raise exception 'simulated interruption'; end;
                    $$
                    """).update();
            owner.sql("""
                    create trigger interrupt_redemption before insert on settlement_redemption
                    for each row execute function interrupt_redemption()
                    """).update();
            assertThatThrownBy(() -> fixture.settlement.process(MARKET, 1)).isInstanceOf(DataAccessException.class)
                    .hasMessageContaining("simulated interruption");
            assertThat(fixture.balance("collateral/" + MARKET)).isEqualTo(100);
            assertThat(fixture.balance("available/alice")).isEqualTo(960);
            assertThat(fixture.count("settlement_redemption")).isZero();
            fixture.assertLedger();
            owner.sql("drop trigger interrupt_redemption on settlement_redemption").update();
            assertThat(fixture.settlement.process(MARKET, 2)).isTrue();
            fixture.assertLedger();
        }
    }

    @Test
    void blocksSettlementWhenThePayoutPlanCannotReconcile() {
        try (var fixture = new Fixture(credentials)) {
            fixture.tradeAndClose();
            fixture.db.sql("update credit_account set balance = 99 where id = 'collateral/resolution-harbour'").update();
            fixture.approve(Resolutions.Outcome.YES);
            assertThat(fixture.status()).isEqualTo("FAILED");
            assertThat(fixture.settlement.process(MARKET, 2)).isFalse();
            assertThat(fixture.service.staffBoard().markets().getFirst().settlement().failure()).contains("reconcile");
            assertThat(fixture.count("settlement_redemption")).isZero();
            assertThat(fixture.receipts("alice").entries()).isEmpty();
        }
    }

    @Test
    void receiptsDistinguishBlockedItemsFromCompletedRedemptions() {
        try (var fixture = new Fixture(credentials)) {
            fixture.tradeAndClose();
            fixture.approve(Resolutions.Outcome.VOID);
            assertThat(fixture.settlement.process(MARKET, 1)).isFalse();
            var paid = fixture.receipts("alice").entries().getFirst();
            fixture.db.sql("update credit_account set balance = 49 where id = 'collateral/resolution-harbour'").update();
            assertThat(fixture.settlement.process(MARKET, 1)).isFalse();
            assertThat(fixture.receipts("alice").entries()).containsExactly(paid);
            var blocked = fixture.receipts("bob").entries().getFirst();
            assertThat(blocked.status()).isEqualTo("BLOCKED");
            assertThat(blocked.plannedCredits()).isEqualTo(50);
            assertThat(blocked.receivedCredits()).isNull();
            assertThat(blocked.redeemedAt()).isNull();
        }
    }

    @Test
    void receiptsPageByExclusiveCursorWithoutDuplicates() {
        try (var fixture = new Fixture(credentials)) {
            // Mint and settle thirteen independent fictional markets, producing 26 real receipts.
            for (int n = 0; n < 13; n++) {
                String market = "receipt-page-" + n;
                var cutoff = java.time.OffsetDateTime.ofInstant(fixture.clock.now.plusSeconds(60), ZoneOffset.UTC);
                fixture.db.sql("""
                        insert into market(id, category, question, closes_at, publication_state)
                        values (:id, 'ENTERTAINMENT', 'Fictional receipt fixture', :cutoff, 'OPEN')
                        """).param("id", market).param("cutoff", cutoff).update();
                fixture.db.sql("insert into market_rule(market_id, evidence_source, rule_text) values (:id, 'Bulletin', 'Fictional rule')")
                        .param("id", market).update();
                fixture.db.sql("insert into resolution_terms(market_id, fallback_source, evidence_deadline) values (:id, 'Mirror', :deadline)")
                        .param("id", market).param("deadline", cutoff.plusHours(1)).update();
                fixture.db.sql("insert into credit_account(id) values (:id)").param("id", "collateral/" + market).update();
                fixture.engine.execute(TradeCommand.pairs(market, "alice", MINT, "mint", 1));
                fixture.clock.now = cutoff.toInstant();
                fixture.engine.execute(TradeCommand.close(market, "close"));
                int version = fixture.service.propose(market, RESOLVER, primary(Resolutions.Outcome.VOID));
                fixture.service.publish(market, version, REVIEWER);
                fixture.clock.now = fixture.clock.now.plus(48, ChronoUnit.HOURS);
                fixture.service.finalizeOutcome(market, version, REVIEWER);
                assertThat(fixture.settlement.process(market, 2)).isTrue();
            }
            var first = fixture.receipts("alice");
            assertThat(first.entries()).hasSize(25);
            assertThat(first.nextBefore()).isEqualTo(first.entries().getLast().id());
            var reads = fixture.context.getBean(ExchangeReadModel.class);
            var second = reads.settlements("alice", Long.parseLong(first.nextBefore()));
            assertThat(second.entries()).hasSize(1).doesNotContainAnyElementsOf(first.entries());
            assertThat(second.nextBefore()).isNull();
            assertThat(reads.settlements("bob", Long.parseLong(first.nextBefore())).entries()).isEmpty();
            assertThatThrownBy(() -> reads.settlements("alice", 0)).hasMessageContaining("Invalid settlement history cursor");
            fixture.assertLedger();
        }
    }

    private static Resolutions.ProposalInput primary(Resolutions.Outcome outcome) {
        return new Resolutions.ProposalInput(outcome, Resolutions.Source.PRIMARY,
                "Archived Harbour Office bulletin.", "The result follows the frozen market rule.");
    }

    private static final class Fixture implements AutoCloseable {
        final String schema = "resolution_" + UUID.randomUUID().toString().replace("-", "");
        final MutableClock clock = new MutableClock();
        final Path credentials;
        ConfigurableApplicationContext context;
        JdbcClient db;
        TradingEngine engine;
        Resolutions service;
        Settlement settlement;

        Fixture(Path credentials) {
            this.credentials = credentials;
            start();
        }

        void start() {
            context = new SpringApplicationBuilder(ForecastApplication.class).profiles("local-web")
                    .initializers(app -> ((GenericApplicationContext) app).registerBean(
                            "resolutionTestClock", Clock.class, () -> clock, definition -> definition.setPrimary(true)))
                    .run("--spring.flyway.schemas=" + schema, "--spring.datasource.hikari.schema=" + schema,
                            "--forecast.accounts-file=" + credentials.resolve("accounts.properties"),
                            "--server.port=0", "--forecast.cutoff-delay=PT1H", "--forecast.settlement-delay=PT1H",
                            "--forecast.pilot-rehearsal=true",
                            "--spring.main.banner-mode=off", "--logging.level.root=ERROR");
            db = context.getBean(JdbcClient.class);
            engine = context.getBean(TradingEngine.class);
            service = context.getBean(Resolutions.class);
            settlement = context.getBean(Settlement.class);
        }

        void restart() {
            context.close();
            start();
        }

        void tradeAndClose() {
            engine.execute(TradeCommand.pairs(MARKET, "alice", MINT, "mint", 1));
            engine.execute(TradeCommand.order(MARKET, "alice", "ask", YES, SELL, 60, 1));
            engine.execute(TradeCommand.order(MARKET, "bob", "bid", YES, BUY, 70, 2));
            clock.now = CUTOFF;
            engine.execute(TradeCommand.close(MARKET, "close"));
            assertThat(balance("reserved/bob")).isZero();
        }

        void approve(Resolutions.Outcome outcome) {
            int version = service.propose(MARKET, RESOLVER, primary(outcome));
            service.publish(MARKET, version, REVIEWER);
            clock.now = CUTOFF.plus(48, ChronoUnit.HOURS);
            service.finalizeOutcome(MARKET, version, REVIEWER);
        }

        long balance(String account) {
            return db.sql("select balance from credit_account where id = :id").param("id", account).query(Long.class).single();
        }

        long count(String table) {
            return db.sql("select count(*) from " + table).query(Long.class).single();
        }

        String status() {
            return db.sql("select status from settlement_batch where market_id = :market")
                    .param("market", MARKET).query(String.class).single();
        }

        ExchangeReadModel.SettlementHistory receipts(String actor) {
            return context.getBean(ExchangeReadModel.class).settlements(actor, Long.MAX_VALUE);
        }

        void assertLedger() {
            assertThat(db.sql("""
                    with postings as (
                        select debit_account as account, -amount as delta from credit_journal
                        union all select credit_account, amount from credit_journal
                    ), net as (select account, sum(delta) as amount from postings group by account)
                    select count(*) from credit_account c left join net n on n.account = c.id
                    where c.balance <> coalesce(n.amount, 0)
                    """).query(Long.class).single()).isZero();
        }

        void restoreDrill() throws IOException, InterruptedException {
            var pilot = context.getBean(PilotRehearsal.class);
            pilot.start("pilot-operator");
            var invite = pilot.invite("pilot-operator");
            pilot.enroll(new PilotRehearsal.EnrollInput(invite.code(), "restore-fixture-passphrase", "NG-LA", true,
                    "rehearsal-terms-v1", "rehearsal-privacy-v1", true, true));
            String target = "forecast_restore_" + UUID.randomUUID().toString().replace("-", "");
            runDocker("createdb", "-U", "forecast_admin", target);
            try {
                var dump = docker("pg_dump", "-U", "forecast_admin", "-Fc", "-n", schema, "forecast")
                        .redirectError(ProcessBuilder.Redirect.INHERIT);
                var restore = docker("pg_restore", "-U", "forecast_admin", "--no-owner", "--exit-on-error",
                        "--single-transaction", "-d", target).redirectError(ProcessBuilder.Redirect.INHERIT);
                for (var process : ProcessBuilder.startPipeline(List.of(dump, restore))) {
                    check(process);
                }
                String sql = """
                        set search_path to %s;
                        select b.status || ':' || c.balance || ':' ||
                          (select count(*) from settlement_redemption) || ':' ||
                          (select sum(amount) from credit_journal where reason = 'SETTLEMENT') || ':' ||
                          (select count(*) from pilot_member) || ':' ||
                          (select sum(amount) from credit_journal where reason = 'PILOT_GRANT')
                        from settlement_batch b join credit_account c on c.id = 'collateral/' || b.market_id;
                        """.formatted(schema);
                assertThat(runDocker("psql", "-X", "-qAt", "-v", "ON_ERROR_STOP=1", "-U", "forecast_admin",
                        "-d", target, "-c", sql).strip()).isEqualTo("PROCESSING:50:1:50:1:1000");
                System.out.println("Restore drill verified the partial payout, remaining collateral, and one pilot account grant.");
            } finally {
                runDocker("dropdb", "-U", "forecast_admin", target);
            }
        }

        private static ProcessBuilder docker(String... command) {
            var args = new java.util.ArrayList<>(List.of("docker", "compose", "-f", "compose.control.yaml", "exec", "-T", "db"));
            args.addAll(List.of(command));
            return new ProcessBuilder(args);
        }

        private static String runDocker(String... command) throws IOException, InterruptedException {
            var process = docker(command).redirectError(ProcessBuilder.Redirect.INHERIT).start();
            check(process);
            return new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        }

        private static void check(Process process) throws InterruptedException {
            if (!process.waitFor(30, TimeUnit.SECONDS)) {
                process.destroyForcibly();
                throw new IllegalStateException("Restore drill command timed out");
            }
            assertThat(process.exitValue()).isZero();
        }

        @Override
        public void close() {
            IsolatedSchemas.close(context, schema);
        }
    }

    private static final class MutableClock extends Clock {
        volatile Instant now = CUTOFF.minusSeconds(5);
        @Override public ZoneId getZone() { return ZoneOffset.UTC; }
        @Override public Clock withZone(ZoneId zone) { return Clock.fixed(now, zone); }
        @Override public Instant instant() { return now; }
    }
}
