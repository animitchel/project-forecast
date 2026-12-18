package com.projectforecast;

import com.projectforecast.web.ComparisonWriter;
import com.projectforecast.web.IncrementalLiquidityProbe;
import com.projectforecast.web.IncrementalLiquidityProbe.Strategy;
import com.projectforecast.web.IncrementalLiquidityProbe.Trial;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Random;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import static org.assertj.core.api.Assertions.assertThat;

class SustainedSamplingTest {
    enum Mode { OFF, ONCE, RETRY }

    record Session(String name, int hold, int bursts, int directMarkets, int markets, int traders,
                   int orders, int workers) {
        Session(String name, int hold) {
            this(name, hold, 1, 0, 10, 40, 2000, 8);
        }

        LiquidityWorkload workload(int seed) {
            var input = LiquidityWorkload.balanced(traders, orders, markets, false);
            var commands = new ArrayList<>(input.phases().getFirst());
            if (name.equals("hot")) {
                // Concentrate eight of every ten blocks without changing seller inventory totals.
                for (int i = 0; i < orders; i++) {
                    var c = commands.get(i);
                    if (i / 20 % 10 < 8) commands.set(i, TradeCommand.order("bench-market-0",
                            c.actor(), c.key(), c.outcome(), c.side(), c.price(), c.quantity()));
                }
            }
            Collections.shuffle(commands, new Random(seed));
            return new LiquidityWorkload(name, traders, markets, List.of(List.copyOf(commands)),
                    orders / 2, orders, false);
        }
    }

    static final List<Session> PLAN = List.of(
            new Session("normal", 0), new Session("short", 250), new Session("boundary", 500),
            new Session("recoverable", 600), new Session("extended", 1000), new Session("exhausted", 2500),
            new Session("bursts", 600, 5, 0, 10, 40, 2000, 8),
            new Session("hot", 600, 3, 1, 10, 40, 2000, 16),
            new Session("distributed", 600, 5, 10, 100, 200, 10000, 32),
            new Session("recovery", 2500, 2, 0, 20, 80, 4000, 8));

    @Test
    void planIsRepeatableAndBalanced() {
        assertThat(PLAN).hasSize(10);
        for (int i = 0; i < PLAN.size(); i++) {
            var session = PLAN.get(i);
            var load = session.workload(6200 + i);
            assertThat(load).isEqualTo(session.workload(6200 + i));
            var commands = load.phases().getFirst();
            assertThat(commands).hasSize(session.orders()).doesNotHaveDuplicates();
            assertThat(commands.stream().map(TradeCommand::market).distinct().count()).isEqualTo(session.markets());
        }
    }

    @Test
    @Timeout(value = 60, unit = TimeUnit.MINUTES)
    @EnabledIfEnvironmentVariable(named = "FORECAST_BENCHMARK", matches = "sustained")
    void sustained() throws Exception {
        for (int i = 0; i < PLAN.size(); i++) {
            var session = PLAN.get(i);
            int seed = 6200 + i;
            var load = session.workload(seed);
            for (int j = 0; j < 3; j++) {
                var mode = Mode.values()[(i + j) % 3];
                System.out.println("START session=" + session.name() + " mode=" + mode);
                measure(session, seed, load, mode, null, 0);
            }
        }
    }

    record Blocking(int direct, int downstream, long released) {}

    // Inspect lock edges from the holding transaction itself, without borrowing another pool connection.
    private Blocking block(TradingScenario s, Session plan, CountDownLatch ready) throws Exception {
        if (plan.hold() == 0) return new Blocking(0, 0, 0);
        var tx = new TransactionTemplate(s.context.getBean(PlatformTransactionManager.class));
        int[] peaks = new int[2];
        for (int burst = 0; burst < plan.bursts(); burst++) {
            if (burst > 0) Thread.sleep(200);
            tx.executeWithoutResult(status -> {
                if (plan.directMarkets() == 0) {
                    s.db.sql("select id from market where id='fictional-award' for update").query(String.class).single();
                } else {
                    for (int m = 0; m < plan.directMarkets(); m++) {
                        s.db.sql("select id from market where id=:id for update")
                                .param("id", "bench-market-" + m).query(String.class).single();
                    }
                }
                long end = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(plan.hold());
                ready.countDown();
                while (System.nanoTime() < end) {
                    var counts = s.db.sql("""
                            with waits as materialized (
                                select distinct pid, pg_blocking_pids(pid) as blockers
                                from pg_locks where not granted and pid is not null
                            ), first_hop as (select pid from waits where pg_backend_pid() = any(blockers))
                            select (select count(*) from first_hop),
                                   count(*) from waits where blockers && array(select pid from first_hop)
                            """).query((row, n) -> new int[]{row.getInt(1), row.getInt(2)}).single();
                    for (int k = 0; k < 2; k++) peaks[k] = Math.max(peaks[k], counts[k]);
                    try {
                        TimeUnit.NANOSECONDS.sleep(Math.min(25_000_000L, Math.max(0, end - System.nanoTime())));
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                        throw new IllegalStateException(e);
                    }
                }
            });
        }
        return new Blocking(peaks[0], peaks[1], System.nanoTime());
    }

    void measure(Session plan, int seed, LiquidityWorkload load, Mode mode,
                 ComparisonWriter writer, int repetition) throws Exception {
        var timings = writer == null ? null : new SamplingTimings();
        String key = repetition + " " + seed + " " + (mode == Mode.OFF ? "OFF" : writer);
        try (var s = new TradingScenario(timings)) {
            load.seed(s);
            load.mint(s.engine);
            int expected = 2 * s.db.sql("select count(*) from market where publication_state='OPEN' and not pilot_only")
                    .query(Integer.class).single();
            var clock = new TradingScenario.MutableClock();
            var probe = new IncrementalLiquidityProbe(s.context, clock);
            var orders = new LiquidityBenchmarkTest.Samples();
            var trials = new ArrayList<Trial>();
            var commits = new ArrayList<Long>();
            var ready = new CountDownLatch(plan.hold() == 0 ? 0 : 1);
            Blocking blocking;
            try (var pool = Executors.newSingleThreadExecutor()) {
                var blocker = pool.submit(() -> block(s, plan, ready));
                assertThat(ready.await(10, TimeUnit.SECONDS)).isTrue();
                orders.run(s.engine, load.phases().getFirst(), mode == Mode.OFF ? null : () -> {
                    var trial = timings == null ? probe.sample(mode == Mode.RETRY ? Strategy.RETRY : Strategy.ONCE)
                            : probe.compareWriter(writer, timings, mode == Mode.RETRY);
                    if (trial.committed()) commits.add(System.nanoTime());
                    trials.add(trial);
                    clock.now = clock.now.plusSeconds(300);
                }, plan.workers(), timings);
                blocking = blocker.get(30, TimeUnit.SECONDS);
            }
            if (mode != Mode.OFF) assertThat(trials).isNotEmpty();
            int streak = 0, longest = 0, first = 0, retries = 0;
            for (var trial : trials) {
                assertThat(trial.rows()).isEqualTo(trial.committed() ? expected : 0);
                assertThat(trial.retries()).isBetween(0, mode == Mode.RETRY ? 2 : 0);
                if (!trial.committed() || trial.retries() > 0) assertThat(trial.failure()).isEqualTo("LOCK_TIMEOUT");
                if (trial.committed() && trial.retries() == 0) first++;
                retries += trial.retries();
                streak = trial.committed() ? 0 : streak + 1;
                longest = Math.max(longest, streak);
            }
            var coverage = s.db.sql("select count(*) from liquidity_sample group by observed_at").query(Integer.class).list();
            assertThat(coverage).hasSize(commits.size()).allMatch(n -> n == expected);
            assertThat(s.db.sql("select count(*) from trade_fill").query(Integer.class).single()).isEqualTo(load.expectedFills());
            TradingScenario.assertInvariants(s.db);
            try (var replay = new TradingScenario()) {
                load.seed(replay);
                s.assertReplay(replay, true);
            }
            long recovery = commits.stream().filter(t -> blocking.released() != 0 && t > blocking.released())
                    .mapToLong(t -> (t - blocking.released()) / 1_000_000).findFirst().orElse(-1);
            if (timings != null) timings.report(key, plan.orders());
            System.out.printf(Locale.ROOT, "SUSTAINED %d %s %s %.2f %s %.3f %d %d %d %d %d %d %d %d%n",
                    seed, plan.name(), mode, plan.orders() * 1e9 / orders.elapsed, orders.summary(),
                    orders.times.getLast() / 1e6, trials.size(), first, commits.size(), retries, longest,
                    recovery, blocking.direct(), blocking.downstream());
        }
    }
}
