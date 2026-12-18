package com.projectforecast;

import java.time.Clock;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;

import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.support.GenericApplicationContext;
import org.springframework.jdbc.core.simple.JdbcClient;

import static org.assertj.core.api.Assertions.assertThat;

public final class TradingScenario implements AutoCloseable {
    private static final Instant BEFORE = Instant.parse("2026-12-02T12:00:00Z");

    // Independent markets can interleave posting IDs. Preserve posting order within each command.
    void assertReplay(TradingScenario replay, boolean concurrentMarkets) {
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
                from credit_journal order by %s
                """.formatted(concurrentMarkets ? "market_id, command_sequence, id" : "id");
        assertThat(replay.db.sql(journal).query().listOfRows())
                .containsExactlyElementsOf(db.sql(journal).query().listOfRows());
    }

    final String schema = "test_" + UUID.randomUUID().toString().replace("-", "");
    final MutableClock clock = new MutableClock();
    final ConfigurableApplicationContext context;
    final JdbcClient db;
    final TradingEngine engine;

    TradingScenario() {
        this(null);
    }

    TradingScenario(SamplingTimings timings) {
        context = new SpringApplicationBuilder(ForecastApplication.class)
                .initializers(app -> {
                    if (timings != null) app.getBeanFactory().addBeanPostProcessor(timings);
                })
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

    public static void assertInvariants(JdbcClient db) {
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

    static final class MutableClock extends Clock {
        volatile Instant now = BEFORE;

        @Override public ZoneId getZone() { return ZoneOffset.UTC; }
        @Override public Clock withZone(ZoneId zone) { return Clock.fixed(now, zone); }
        @Override public Instant instant() { return now; }
    }
}
