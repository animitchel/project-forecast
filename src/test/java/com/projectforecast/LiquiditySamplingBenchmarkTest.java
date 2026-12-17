package com.projectforecast;

import com.projectforecast.web.IncrementalLiquidityProbe;
import com.projectforecast.web.IncrementalLiquidityProbe.Strategy;
import com.projectforecast.web.IncrementalLiquidityProbe.Trial;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Future;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import static org.assertj.core.api.Assertions.assertThat;

@Timeout(value = 3, unit = TimeUnit.MINUTES)
class LiquiditySamplingBenchmarkTest {
    @Test
    void marketLockTimeoutRollsBackEarlierMarkets() throws Exception {
        try (var s = new TradingScenario(); var worker = Executors.newSingleThreadExecutor()) {
            var load = LiquidityWorkload.balanced(20, 400, 10, false);
            load.seed(s);
            var probe = new IncrementalLiquidityProbe(s.context, s.clock);
            var lock = new TransactionTemplate(s.context.getBean(PlatformTransactionManager.class));
            lock.executeWithoutResult(status -> {
                // Same market lock as order admission. Earlier market IDs are already written when this row blocks.
                s.db.sql("select id from market where id='bench-market-9' for update").query(String.class).single();
                var capture = worker.submit(() -> probe.capture(ignored -> {}));
                try {
                    capture.get(10, TimeUnit.SECONDS);
                    throw new AssertionError("Expected lock timeout");
                } catch (java.util.concurrent.ExecutionException failure) {
                    Throwable cause = failure.getCause();
                    while (cause.getCause() != null) cause = cause.getCause();
                    assertThat(cause).isInstanceOf(SQLException.class);
                    assertThat(((SQLException) cause).getSQLState()).isEqualTo("55P03");
                } catch (Exception e) {
                    throw new AssertionError(e);
                }
            });
            assertThat(s.db.sql("select count(*) from liquidity_sample").query(Long.class).single()).isZero();
            probe.capture(ignored -> {});
            assertThat(s.db.sql("select count(*) from liquidity_sample").query(Long.class).single())
                    .isEqualTo(2 * s.db.sql("select count(*) from market where publication_state='OPEN' and not pilot_only")
                            .query(Long.class).single());
            TradingScenario.assertInvariants(s.db);
        }
    }
    @Test
    void compareContention() throws Exception {
        boolean extended = "sampling".equals(System.getenv("FORECAST_BENCHMARK"));
        try (var s = new TradingScenario(); var worker = Executors.newSingleThreadExecutor()) {
            var load = LiquidityWorkload.balanced(20, 400, 10, false);
            load.seed(s);
            var probe = new IncrementalLiquidityProbe(s.context, s.clock);
            var tx = new TransactionTemplate(s.context.getBean(PlatformTransactionManager.class));
            for (int round = 0; round < (extended ? 5 : 1); round++) {
                for (var strategy : Strategy.values()) {
                    var before = s.db.sql("select count(*) from liquidity_sample").query(Long.class).single();
                    Future<Trial> future = tx.execute(status -> {
                        s.db.sql("select id from market where id='bench-market-9' for update").query(String.class).single();
                        var task = worker.submit(() -> probe.sample(strategy));
                        try {
                            Thread.sleep(600);
                        } catch (InterruptedException e) {
                            Thread.currentThread().interrupt();
                            throw new IllegalStateException(e);
                        }
                        return task;
                    });
                    var trial = future.get(10, TimeUnit.SECONDS);
                    check(trial, eligibleRows(s));
                    assertThat(s.db.sql("select count(*) from liquidity_sample").query(Long.class).single())
                            .isEqualTo(before + trial.rows());
                    System.out.println("LOCK strategy=" + strategy + " round=" + round + " " + trial);
                    s.clock.now = s.clock.now.plusSeconds(300);
                }
            }
            TradingScenario.assertInvariants(s.db);
        }
    }

    private static int eligibleRows(TradingScenario s) {
        return 2 * s.db.sql("select count(*) from market where publication_state='OPEN' and not pilot_only")
                .query(Integer.class).single();
    }

    private static void check(Trial trial, int expected) {
        assertThat(trial.rows()).isEqualTo(trial.committed() ? expected : 0);
        assertThat(trial.retries()).isBetween(0, 2);
        if (!trial.committed() || trial.retries() > 0) assertThat(trial.failure()).isIn("LOCK_TIMEOUT", "SERIALIZATION");
    }

    @Test
    @EnabledIfEnvironmentVariable(named = "FORECAST_BENCHMARK", matches = "sampling")
    void pairedTrading() throws Exception {
        var methods = new Strategy[] {null, Strategy.ONCE, Strategy.RETRY, Strategy.NOWAIT};
        for (int pair = 0; pair < 4; pair++) {
            for (int i = 0; i < methods.length; i++) measure(pair, methods[(pair + i) % methods.length], false);
        }
    }

    @Test
    @EnabledIfEnvironmentVariable(named = "FORECAST_BENCHMARK", matches = "sampling")
    void tradingDuringRecovery() throws Exception {
        for (int pair = 0; pair < 4; pair++) {
            measure(pair, pair % 2 == 0 ? Strategy.ONCE : Strategy.RETRY, true);
            measure(pair, pair % 2 == 0 ? Strategy.RETRY : Strategy.ONCE, true);
        }
    }

    private void measure(int pair, Strategy strategy, boolean contention) throws Exception {
        var load = LiquidityWorkload.balanced(20, 400, 10, false);
        try (var s = new TradingScenario()) {
            load.seed(s);
            load.mint(s.engine);
            int expected = eligibleRows(s);
            var clock = new TradingScenario.MutableClock();
            var probe = new IncrementalLiquidityProbe(s.context, clock);
            var orders = new LiquidityBenchmarkTest.Samples();
            List<Trial> trials = new ArrayList<>();
            var ready = new CountDownLatch(contention ? 1 : 0);
            try (var pool = Executors.newSingleThreadExecutor()) {
                // Block one additional fixture, not an order's own market, to isolate sampling interference.
                var blocker = pool.submit(() -> {
                    if (!contention) return;
                    var tx = new TransactionTemplate(s.context.getBean(PlatformTransactionManager.class));
                    tx.executeWithoutResult(status -> {
                        s.db.sql("select id from market where id='fictional-award' for update").query(String.class).single();
                        ready.countDown();
                        try {
                            Thread.sleep(600);
                        } catch (InterruptedException e) {
                            Thread.currentThread().interrupt();
                            throw new IllegalStateException(e);
                        }
                    });
                });
                assertThat(ready.await(5, TimeUnit.SECONDS)).isTrue();
                orders.run(s.engine, load.phases().getFirst(), strategy == null ? null : () -> {
                    trials.add(probe.sample(strategy));
                    clock.now = clock.now.plusSeconds(300);
                });
                blocker.get(10, TimeUnit.SECONDS);
            }
            if (strategy != null) assertThat(trials).isNotEmpty();
            trials.forEach(t -> check(t, expected));
            int successes = (int) trials.stream().filter(Trial::committed).count();
            var coverage = s.db.sql("select count(*) from liquidity_sample group by observed_at").query(Integer.class).list();
            assertThat(coverage).hasSize(successes).allMatch(n -> n == expected);
            assertThat(s.db.sql("select count(*) from trade_fill").query(Integer.class).single()).isEqualTo(200);
            TradingScenario.assertInvariants(s.db);
            try (var replay = new TradingScenario()) {
                load.seed(replay);
                s.assertReplay(replay, true);
            }
            System.out.println((contention ? "CONTENDED" : "PAIRED") + " pair=" + pair + " strategy=" + (strategy == null ? "OFF" : strategy) + " orders_ms=" + orders.summary()
                    + " captures=" + successes + "/" + trials.size() + " retries=" + trials.stream().mapToInt(Trial::retries).sum()
                    + " capture_ms=" + trials.stream().map(Trial::millis).toList());
        }
    }
}
