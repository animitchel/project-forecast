package com.projectforecast;

import java.time.Clock;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Random;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.support.GenericApplicationContext;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.simple.JdbcClient;

import static com.projectforecast.TradeCommand.Operation.MERGE;
import static com.projectforecast.TradeCommand.Operation.MINT;
import static com.projectforecast.TradeCommand.Outcome.NO;
import static com.projectforecast.TradeCommand.Outcome.YES;
import static com.projectforecast.TradeCommand.Side.BUY;
import static com.projectforecast.TradeCommand.Side.SELL;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class TradingEngineTest {
    private static final String FINAL = "fictional-final";
    private static final String AWARD = "fictional-award";
    private static final Instant BEFORE = Instant.parse("2026-12-02T12:00:00Z");
    private static final Instant CUTOFF = Instant.parse("2100-01-01T00:00:00Z");
    private Scenario scenario;
    private JdbcClient db;
    private TradingEngine engine;

    @BeforeEach
    void freshSchema() {
        scenario = new Scenario();
        db = scenario.db;
        engine = scenario.engine;
    }

    @AfterEach
    void cleanSchema() {
        if (scenario != null) {
            scenario.close();
        }
    }

    @Test
    void databaseAuthenticationAndRuntimePermissions() throws Exception {
        var env = scenario.context.getEnvironment();
        String url = env.getRequiredProperty("spring.datasource.url");
        for (String role : List.of("forecast_app", "forecast")) {
            for (String password : List.of("", "wrong-password")) {
                assertThatThrownBy(() -> {
                    try (var connection = java.sql.DriverManager.getConnection(url, role, password)) {
                        // Unexpected success must still close the connection.
                    }
                }).isInstanceOf(java.sql.SQLException.class);
            }
        }
        // Startup checks the real password inside PostgreSQL. Also check host TCP policy.
        assertThat(System.getenv().containsKey("FORECAST_DB_ADMIN_PASSWORD")).isFalse();
        assertThatThrownBy(() -> {
            try (var connection = java.sql.DriverManager.getConnection(url, "forecast_admin", "wrong-password")) {
                // Unexpected success must still close the connection.
            }
        }).isInstanceOf(java.sql.SQLException.class).satisfies(error ->
                assertThat(((java.sql.SQLException) error).getSQLState()).isEqualTo("28000"));
        assertThat(db.sql("select current_user").query(String.class).single()).isEqualTo("forecast_app");
        var owner = IsolatedSchemas.owner(scenario.context, scenario.schema);
        assertThat(owner.sql("select current_user").query(String.class).single()).isEqualTo("forecast");
        assertThat(db.sql("select has_database_privilege(current_user, current_database(), 'CREATE') or has_database_privilege(current_user, current_database(), 'TEMP')").query(Boolean.class).single()).isFalse();
        for (String forbidden : List.of(
                "create table forbidden_runtime_table (id integer)",
                "alter table credit_journal disable trigger immutable_credit_journal",
                "update credit_journal set amount = 1",
                "update trader set id = id",
                "update trader_preferences set trader_id = trader_id",
                "update watched_market set market_id = market_id",
                "delete from watched_market",
                "update trader set eligible = false",
                "delete from credit_journal",
                "truncate credit_journal",
                "update settlement_redemption set redeemed_at = now()",
                "delete from pilot_audit",
                "set role forecast")) {
            // Assert an actual permission failure, rather than a syntax or constraint error.
            assertThatThrownBy(() -> db.sql(forbidden).update())
                    .hasRootCauseInstanceOf(java.sql.SQLException.class)
                    .satisfies(error -> {
                        Throwable cause = error;
                        while (cause.getCause() != null) cause = cause.getCause();
                        assertThat(((java.sql.SQLException) cause).getSQLState()).isEqualTo("42501");
                    });
        }
        assertThat(db.sql("select has_table_privilege(current_user, 'flyway_schema_history', 'SELECT')").query(Boolean.class).single()).isFalse();
        engine.execute(TradeCommand.pairs(FINAL, "alice", MINT, "permission-control", 1));
        assertThat(balance("available/alice")).isEqualTo(900);
        assertInvariants(db);
    }

    @Test
    void mintsAndMergesOnlyAvailableWholePairs() {
        engine.execute(TradeCommand.pairs(FINAL, "alice", MINT, "mint", 3));
        engine.execute(TradeCommand.order(FINAL, "alice", "sell", YES, SELL, 60, 2));
        assertThatThrownBy(() -> engine.execute(TradeCommand.pairs(FINAL, "alice", MERGE, "merge", 2)))
                .isInstanceOf(TradeCommand.RejectedCommand.class);
        engine.execute(TradeCommand.pairs(FINAL, "alice", MERGE, "merge", 1));
        assertThat(balance("available/alice")).isEqualTo(800);
        assertThat(balance("collateral/" + FINAL)).isEqualTo(200);
        assertInvariants(db);
    }

    @Test
    void matchesBestAskThenOldestAndKeepsPartialFillPriority() {
        engine.execute(TradeCommand.pairs(FINAL, "alice", MINT, "mint", 6));
        long expensive = engine.execute(TradeCommand.order(FINAL, "alice", "expensive", YES, SELL, 60, 1));
        long older = engine.execute(TradeCommand.order(FINAL, "alice", "older", YES, SELL, 50, 2));
        long newer = engine.execute(TradeCommand.order(FINAL, "alice", "newer", YES, SELL, 50, 2));
        engine.execute(TradeCommand.order(FINAL, "alice", "other-outcome", NO, SELL, 40, 1));
        engine.execute(TradeCommand.order(FINAL, "bob", "buy1", YES, BUY, 70, 1));
        engine.execute(TradeCommand.order(FINAL, "bob", "buy2", YES, BUY, 70, 4));
        assertThat(db.sql("""
                select maker_sequence || ':' || price || ':' || quantity as fill
                from trade_fill order by taker_sequence, price, maker_sequence
                """).query(String.class).list()).containsExactly(
                older + ":50:1", older + ":50:1", newer + ":50:2", expensive + ":60:1");
        assertThat(balance("available/bob")).isEqualTo(740);
        assertThat(balance("reserved/bob")).isZero();
        assertInvariants(db);
    }

    @Test
    void incomingSellUsesHighestRestingBidAndCancelsOnlyUnfilledQuantity() {
        engine.execute(TradeCommand.pairs(FINAL, "alice", MINT, "mint", 4));
        long low = engine.execute(TradeCommand.order(FINAL, "bob", "low", YES, BUY, 55, 3));
        long high = engine.execute(TradeCommand.order(FINAL, "bob", "high", YES, BUY, 65, 1));
        engine.execute(TradeCommand.order(FINAL, "alice", "sell", YES, SELL, 50, 2));
        assertThat(db.sql("select price from trade_fill order by price desc").query(Integer.class).list())
                .containsExactly(65, 55);
        assertThat(engine.execute(TradeCommand.cancel(FINAL, "bob", "cancel-filled", high))).isZero();
        assertThat(engine.execute(TradeCommand.cancel(FINAL, "bob", "cancel", low))).isEqualTo(2);
        assertThat(balance("available/bob")).isEqualTo(880);
        assertInvariants(db);
    }

    @Test
    void rejectsSelfTradeIneligibleActorUnownedOrderAndOutOfRangeInputs() {
        engine.execute(TradeCommand.pairs(FINAL, "alice", MINT, "mint", 1));
        long ask = engine.execute(TradeCommand.order(FINAL, "alice", "sell", YES, SELL, 60, 1));
        assertThatThrownBy(() -> engine.execute(TradeCommand.order(FINAL, "alice", "self", YES, BUY, 60, 1)))
                .hasMessage("Order would self-trade");
        assertThatThrownBy(() -> engine.execute(TradeCommand.order(FINAL, "maintenance", "bad", YES, BUY, 60, 1)))
                .hasMessage("Fixture account is ineligible");
        assertThatThrownBy(() -> engine.execute(TradeCommand.cancel(FINAL, "bob", "wrong", ask)))
                .hasMessage("Order not found for actor");
        assertThatThrownBy(() -> TradeCommand.order(FINAL, "bob", "overflow", YES, BUY, 99, Long.MAX_VALUE))
                .isInstanceOf(TradeCommand.RejectedCommand.class);
        assertThatThrownBy(() -> TradeCommand.order(FINAL, "bob", "price", YES, BUY, 100, 1))
                .isInstanceOf(TradeCommand.RejectedCommand.class);
        assertThat(count("trade_fill")).isZero();
        assertThat(count("trade_command")).isEqualTo(2);
        assertInvariants(db);
    }

    @Test
    void closesAtUtcCutoffAndReleasesBothKindsOfReserve() {
        engine.execute(TradeCommand.pairs(FINAL, "alice", MINT, "mint", 1));
        engine.execute(TradeCommand.order(FINAL, "alice", "sell", YES, SELL, 60, 1));
        var bid = TradeCommand.order(FINAL, "bob", "buy", YES, BUY, 59, 1);
        long order = engine.execute(bid);
        var close = TradeCommand.close(FINAL, "close");
        assertThatThrownBy(() -> engine.execute(close)).hasMessage("Market cutoff has not passed");
        scenario.clock.now = CUTOFF;
        assertThatThrownBy(() -> engine.execute(TradeCommand.order(FINAL, "bob", "late", YES, BUY, 70, 1)))
                .hasMessage("Market is closed");
        assertThat(engine.execute(close)).isEqualTo(2);
        assertThat(engine.execute(close)).isEqualTo(2);
        assertThat(engine.execute(bid)).isEqualTo(order);
        assertThat(db.sql("select status from trade_order").query(String.class).list())
                .containsExactly("CANCELLED", "CANCELLED");
        assertThat(balance("available/bob")).isEqualTo(1000);
        assertThat(balance("collateral/" + FINAL)).isEqualTo(100);
        assertInvariants(db);
    }

    @Test
    void concurrentDuplicateReturnsOriginalResultAndReservesOnce() throws Exception {
        var order = TradeCommand.order(FINAL, "alice", "same", YES, BUY, 70, 8);
        assertThat(race(() -> engine.execute(order), () -> engine.execute(order))).containsExactly(1L, 1L);
        assertThatThrownBy(() -> engine.execute(TradeCommand.order(FINAL, "alice", "same", YES, BUY, 70, 9)))
                .hasMessage("Request key already used with different inputs");
        assertThat(balance("reserved/alice")).isEqualTo(560);
        assertThat(count("trade_command")).isEqualTo(1);
        assertInvariants(db);
    }

    @Test
    void concurrentMarketsCannotSpendTheSameCredits() throws Exception {
        var left = TradeCommand.order(FINAL, "alice", "left", YES, BUY, 80, 10);
        var right = TradeCommand.order(AWARD, "alice", "right", NO, BUY, 80, 10);
        assertThat(race(() -> accepted(left), () -> accepted(right))).containsExactlyInAnyOrder(true, false);
        assertThat(balance("reserved/alice")).isEqualTo(800);
        assertThat(count("trade_order")).isEqualTo(1);
        assertInvariants(db);
    }

    @Test
    void concurrentFillAndCancelFollowCommittedMarketSequence() throws Exception {
        engine.execute(TradeCommand.pairs(FINAL, "alice", MINT, "mint", 1));
        long ask = engine.execute(TradeCommand.order(FINAL, "alice", "sell", YES, SELL, 60, 1));
        var order = TradeCommand.order(FINAL, "bob", "buy", YES, BUY, 70, 1);
        var cancel = TradeCommand.cancel(FINAL, "alice", "cancel", ask);
        List<Long> results = race(() -> engine.execute(order), () -> engine.execute(cancel));
        boolean fillWon = results.getFirst() == 3;
        assertThat(results.getLast()).isEqualTo(fillWon ? 0 : 1);
        assertThat(count("trade_fill")).isEqualTo(fillWon ? 1 : 0);
        assertInvariants(db);
    }

    @Test
    void databaseFailureRollsBackEveryEffectAndTheSameRequestCanRecover() {
        engine.execute(TradeCommand.pairs(FINAL, "alice", MINT, "mint", 1));
        engine.execute(TradeCommand.order(FINAL, "alice", "sell", YES, SELL, 60, 1));
        var owner = IsolatedSchemas.owner(scenario.context, scenario.schema);
        owner.sql("""
                create function fail_fill() returns trigger language plpgsql as $$
                begin raise exception 'injected fill failure'; end;
                $$
                """).update();
        owner.sql("create trigger fail_fill before insert on trade_fill for each row execute function fail_fill()").update();
        var order = TradeCommand.order(FINAL, "bob", "retry", YES, BUY, 70, 1);
        assertThatThrownBy(() -> engine.execute(order)).isInstanceOf(DataAccessException.class)
                .hasMessageContaining("injected fill failure");
        assertThat(balance("available/bob")).isEqualTo(1000);
        assertThat(count("trade_order")).isEqualTo(1);
        assertThat(count("trade_command")).isEqualTo(2);
        assertInvariants(db);
        owner.sql("drop trigger fail_fill on trade_fill").update();
        assertThat(engine.execute(order)).isEqualTo(3);
        assertThat(count("trade_fill")).isEqualTo(1);
        assertThatThrownBy(() -> owner.sql("delete from credit_journal").update())
                .isInstanceOf(DataAccessException.class).hasMessageContaining("append-only");
        assertInvariants(db);
    }

    @Test
    void replayAcceptedCommandsRebuildsStateAfterSeededMixedOperations() {
        var random = new Random(38);
        for (int i = 0; i < 100; i++) {
            String market = random.nextBoolean() ? FINAL : AWARD;
            String actor = random.nextBoolean() ? "alice" : "bob";
            String key = "random-" + i;
            long quantity = random.nextInt(1, 4);
            var outcome = random.nextBoolean() ? YES : NO;
            var command = switch (random.nextInt(5)) {
                case 0 -> TradeCommand.pairs(market, actor, MINT, key, quantity);
                case 1 -> TradeCommand.pairs(market, actor, MERGE, key, quantity);
                case 2 -> TradeCommand.order(market, actor, key, outcome, BUY, random.nextInt(1, 100), quantity);
                case 3 -> TradeCommand.order(market, actor, key, outcome, SELL, random.nextInt(1, 100), quantity);
                default -> TradeCommand.cancel(market, actor, key, random.nextLong(1, i + 2L));
            };
            scenario.clock.now = BEFORE.plusSeconds(i);
            accepted(command);
            assertInvariants(db);
        }
        assertThat(count("trade_fill")).isPositive();
        scenario.clock.now = CUTOFF;
        engine.execute(TradeCommand.close(FINAL, "close"));
        engine.execute(TradeCommand.close(AWARD, "close"));
        try (var replay = new Scenario()) {
            List<Accepted> history = db.sql("select * from trade_command order by audit_id").query((row, index) -> {
                String outcome = row.getString("outcome");
                String side = row.getString("side");
                var command = new TradeCommand(row.getString("market_id"), row.getString("actor"),
                        TradeCommand.Operation.valueOf(row.getString("operation")), row.getString("request_key"),
                        outcome.isEmpty() ? null : TradeCommand.Outcome.valueOf(outcome),
                        side.isEmpty() ? null : TradeCommand.Side.valueOf(side),
                        row.getInt("price"), row.getLong("quantity"), row.getLong("order_sequence"));
                return new Accepted(command, row.getObject("accepted_at", OffsetDateTime.class).toInstant(),
                        row.getLong("result"));
            }).list();
            for (Accepted item : history) {
                replay.clock.now = item.time();
                assertThat(replay.engine.execute(item.command())).isEqualTo(item.result());
            }
            assertInvariants(replay.db);
            for (String projection : List.of("credit_account", "position", "trade_order", "trade_fill", "market")) {
                String sql = "select row_to_json(t)::text from " + projection + " t order by 1";
                assertThat(replay.db.sql(sql).query(String.class).list())
                        .containsExactlyElementsOf(db.sql(sql).query(String.class).list());
            }
            String journal = """
                    select debit_account, credit_account, amount, market_id, command_sequence, reason
                    from credit_journal order by id
                    """;
            assertThat(replay.db.sql(journal).query().listOfRows())
                    .containsExactlyElementsOf(db.sql(journal).query().listOfRows());
        }
    }

    private boolean accepted(TradeCommand command) {
        try {
            engine.execute(command);
            return true;
        } catch (TradeCommand.RejectedCommand ignored) {
            return false;
        }
    }

    private static <T> List<T> race(Callable<T> left, Callable<T> right) throws Exception {
        var start = new CyclicBarrier(2);
        try (var pool = Executors.newFixedThreadPool(2)) {
            var first = pool.submit(() -> { start.await(10, TimeUnit.SECONDS); return left.call(); });
            var second = pool.submit(() -> { start.await(10, TimeUnit.SECONDS); return right.call(); });
            return List.of(first.get(10, TimeUnit.SECONDS), second.get(10, TimeUnit.SECONDS));
        }
    }

    private long count(String table) {
        return db.sql("select count(*) from " + table).query(Long.class).single();
    }

    private long balance(String account) {
        return db.sql("select balance from credit_account where id = :id").param("id", account)
                .query(Long.class).single();
    }

    private static void assertInvariants(JdbcClient db) {
        assertThat(db.sql("select sum(balance)::bigint from credit_account").query(Long.class).single()).isZero();
        assertThat(db.sql("""
                with postings as (
                    select debit_account as account, -amount as delta from credit_journal
                    union all select credit_account, amount from credit_journal
                ), net as (select account, sum(delta) as amount from postings group by account)
                select count(*) from credit_account c left join net n on c.id = n.account
                where c.balance <> coalesce(n.amount, 0)
                """).query(Long.class).single()).isZero();
        assertThat(db.sql("""
                select count(*) from credit_account c
                where c.id like 'reserved/%' and c.balance <> (
                    select coalesce(sum(price * remaining), 0) from trade_order o
                    where o.status = 'OPEN' and o.side = 'BUY' and c.id = 'reserved/' || o.trader_id)
                """).query(Long.class).single()).isZero();
        assertThat(db.sql("""
                select count(*) from position p where p.reserved <> (
                    select coalesce(sum(remaining), 0) from trade_order o
                    where o.status = 'OPEN' and o.side = 'SELL' and o.trader_id = p.trader_id
                      and o.market_id = p.market_id and o.outcome = p.outcome)
                """).query(Long.class).single()).isZero();
        assertThat(db.sql("""
                select count(*) from market m cross join (values ('YES'), ('NO')) outcome(name)
                join credit_account c on c.id = 'collateral/' || m.id
                where c.balance <> 100 * (select coalesce(sum(available + reserved), 0) from position p
                    where p.market_id = m.id and p.outcome = outcome.name)
                """).query(Long.class).single()).isZero();
    }

    private record Accepted(TradeCommand command, Instant time, long result) {}

    private static final class Scenario implements AutoCloseable {
        final String schema = "test_" + UUID.randomUUID().toString().replace("-", "");
        final MutableClock clock = new MutableClock();
        final ConfigurableApplicationContext context;
        final JdbcClient db;
        final TradingEngine engine;

        Scenario() {
            context = new SpringApplicationBuilder(ForecastApplication.class)
                    .initializers(app -> ((GenericApplicationContext) app).registerBean(
                            "prototypeTestClock", Clock.class, () -> clock, definition -> definition.setPrimary(true)))
                    .run("--spring.flyway.schemas=" + schema, "--spring.datasource.hikari.schema=" + schema,
                            "--spring.main.banner-mode=off", "--logging.level.root=WARN",
                            "--spring.datasource.hikari.connection-timeout=5000",
                            "--spring.datasource.hikari.connection-init-sql=SET statement_timeout = '5s'");
            db = context.getBean(JdbcClient.class);
            engine = context.getBean(TradingEngine.class);
        }

        @Override
        public void close() {
            IsolatedSchemas.close(context, schema);
        }
    }

    private static final class MutableClock extends Clock {
        volatile Instant now = BEFORE;

        @Override public ZoneId getZone() { return ZoneOffset.UTC; }
        @Override public Clock withZone(ZoneId zone) { return Clock.fixed(now, zone); }
        @Override public Instant instant() { return now; }
    }
}
