package com.projectforecast;

import com.projectforecast.web.IncrementalLiquidityProbe;
import com.projectforecast.web.LiquidityProbe;
import com.projectforecast.web.LiquidityProbe.Totals;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;

class LiquidityBenchmarkTest {
    @Test
    @Timeout(value = 20, unit = TimeUnit.MINUTES)
    void benchmark() throws Exception {
        var workloads = new ArrayList<>(LiquidityWorkload.standard());
        if ("extended".equals(System.getenv("FORECAST_BENCHMARK"))) workloads.addAll(LiquidityWorkload.extended());
        for (var workload : workloads) System.out.println(measure(workload, false));
        if ("extended".equals(System.getenv("FORECAST_BENCHMARK"))) {
            var concurrent = LiquidityWorkload.balanced(50, 1000, 10, true);
            System.out.println(measure(concurrent, false));
            System.out.println(measure(concurrent, true));
        }
    }

    @Test
    @Timeout(value = 3, unit = TimeUnit.MINUTES)
    void samplingOverhead() throws Exception {
        var load = LiquidityWorkload.balanced(20, 400, 10, false);
        for (int pair = 1; pair <= 4; pair++) {
            boolean first = pair % 2 == 0;
            System.out.println(sample(load, pair, first));
            System.out.println(sample(load, pair, !first));
        }
    }

    private String sample(LiquidityWorkload load, int pair, boolean enabled) throws Exception {
        try (var scenario = new TradingScenario()) {
            load.seed(scenario);
            load.mint(scenario.engine);
            var clock = new TradingScenario.MutableClock();
            var probe = new IncrementalLiquidityProbe(scenario.context, clock);
            var orders = new Samples();
            var captures = new Samples();
            Runnable sampler = () -> {
                probe.capture(captures.times::add);
                clock.now = clock.now.plusSeconds(300);
            };
            var batch = load.phases().getFirst();
            orders.run(scenario.engine, batch, enabled ? sampler : null);
            if (enabled) assertThat(captures.times).isNotEmpty();
            var eligible = scenario.db.sql("""
                    select count(*) from market where publication_state = 'OPEN' and not pilot_only
                    """).query(Long.class).single();
            var coverage = scenario.db.sql("""
                    select count(*) from liquidity_sample group by observed_at
                    """).query(Long.class).list();
            assertThat(coverage).hasSize(captures.times.size());
            for (long rows : coverage) assertThat(rows).isEqualTo(2 * eligible);
            var totals = new LiquidityProbe(scenario.context, scenario.clock).read(ignored -> {});
            assertThat(totals).isEqualTo(new Totals(batch.size(), 0, load.expectedFilledOrders(),
                    load.expectedFills(), load.expectedFills()));
            TradingScenario.assertInvariants(scenario.db);
            try (var replay = new TradingScenario()) {
                load.seed(replay);
                scenario.assertReplay(replay, true);
            }
            return String.format(Locale.ROOT,
                    "SAMPLING pair=%d enabled=%s orders=%d orders/s=%.2f order_ms=%s captures=%d capture_ms=%s",
                    pair, enabled, batch.size(), batch.size() * 1e9 / orders.elapsed,
                    orders.summary(), captures.times.size(), captures.summary());
        }
    }

    private String measure(LiquidityWorkload load, boolean incremental) throws Exception {
        try (var scenario = new TradingScenario()) {
            load.seed(scenario);
            load.mint(scenario.engine);
            var probe = new LiquidityProbe(scenario.context, scenario.clock);
            var delta = new IncrementalLiquidityProbe(scenario.context, scenario.clock);
            var reads = new Samples();
            var orders = new Samples();
            var cancels = new Samples();
            Runnable reader = incremental ? () -> delta.observe(reads.times::add) : () -> probe.read(reads.times::add);
            for (var phase : load.phases()) {
                orders.run(scenario.engine, phase, load.observe() ? reader : null);
            }
            if (incremental) delta.verify();
            int n = orders.times.size();
            int open = n - load.expectedFilledOrders();
            var snapshots = new Samples();
            assertThat(probe.read(snapshots.times::add)).isEqualTo(new Totals(n, open,
                    load.expectedFilledOrders(), load.expectedFills(), load.expectedFills()));
            if (n >= 5000) {
                profile(probe, n + "-initial");
                var owner = IsolatedSchemas.owner(scenario.context, scenario.schema);
                owner.sql("ANALYZE market, trade_order, trade_command, trade_fill").update();
                profile(probe, n + "-analyzed");
                var full = new Samples();
                var unchanged = new Samples();
                var single = new Samples();
                delta.compare("bench-market-0", 7, full.times::add, unchanged.times::add, single.times::add);
                System.out.printf("DELTA orders=%d count=7 full_ms=%s unchanged_ms=%s single_ms=%s%n",
                        n, full.summary(), unchanged.summary(), single.summary());
            }
            TradingScenario.assertInvariants(scenario.db);
            assertThat(scenario.db.sql("""
                    with legs as (
                        select market_id, maker_sequence as seq, quantity from trade_fill
                        union all select market_id, taker_sequence, quantity from trade_fill
                    )
                    select count(*) from trade_order o left join (
                        select market_id, seq, sum(quantity) as executed from legs group by market_id, seq
                    ) e on e.market_id = o.market_id and e.seq = o.sequence
                    where o.quantity <> o.remaining + coalesce(e.executed, 0)
                    """).query(Long.class).single()).isZero();
            if (load.name().equals("sweep")) {
                assertThat(scenario.db.sql("select distinct price from trade_order where status = 'OPEN'")
                        .query(Integer.class).list()).containsExactly(52);
            }

            var releases = scenario.db.sql("""
                    select market_id, trader_id, sequence from trade_order where status = 'OPEN'
                    order by market_id, sequence
                    """).query((row, i) -> TradeCommand.cancel(row.getString(1), row.getString(2),
                            "release-" + i, row.getLong(3))).list();
            assertThat(releases).hasSize(open);
            if (open > 0) cancels.run(scenario.engine, releases, null);
            assertThat(probe.read(ignored -> {})).isEqualTo(new Totals(n, 0,
                    load.expectedFilledOrders(), load.expectedFills(), load.expectedFills()));
            assertThat(scenario.db.sql("select count(*) from trade_command where operation in ('ORDER','CANCEL')")
                    .query(Long.class).single()).isEqualTo(n + open);
            TradingScenario.assertInvariants(scenario.db);
            try (var replay = new TradingScenario()) {
                load.seed(replay);
                scenario.assertReplay(replay, load.markets() > 1);
            }
            return String.format(Locale.ROOT,
                    "BENCH %s traders=%d markets=%d orders=%d orders/s=%.2f fills=%d filledOrders=%d errors=0 "
                    + "order_ms=%s cancels=%d cancel_ms=%s snapshot_ms=%s reads=%d concurrent_ms=%s reader=%s",
                    load.name(), load.traders(), load.markets(), n, n * 1e9 / orders.elapsed,
                    load.expectedFills(), load.expectedFilledOrders(), orders.summary(), open, cancels.summary(),
                    snapshots.summary(), reads.times.size(), reads.summary(), incremental ? "incremental" : load.observe() ? "full" : "none");
        }
    }

    @Test
    void incrementalRefreshTracksFillsRetriesCancellationCutoffAndRestart() {
        try (var scenario = new TradingScenario()) {
            var load = LiquidityWorkload.balanced(10, 100, 2, false);
            load.seed(scenario);
            var delta = new IncrementalLiquidityProbe(scenario.context, scenario.clock);
            assertThat(delta.verify()).isGreaterThanOrEqualTo(2);
            assertThat(delta.verify()).isZero();
            String market = "bench-market-0";
            var engine = scenario.engine;
            engine.execute(TradeCommand.pairs(market, "bench-user-0", TradeCommand.Operation.MINT, "mint", 3));
            long ask = engine.execute(TradeCommand.order(market, "bench-user-0", "ask", TradeCommand.Outcome.YES,
                    TradeCommand.Side.SELL, 50, 3));
            assertThat(delta.verify()).isOne();
            scenario.clock.now = scenario.clock.now.plusSeconds(15);
            var buy = TradeCommand.order(market, "bench-user-1", "buy", TradeCommand.Outcome.YES,
                    TradeCommand.Side.BUY, 50, 1);
            long id = engine.execute(buy);
            assertThat(delta.verify()).isOne();
            assertThat(engine.execute(buy)).isEqualTo(id);
            assertThat(delta.verify()).isZero();
            engine.execute(TradeCommand.cancel(market, "bench-user-0", "cancel", ask));
            assertThat(delta.verify()).isOne();
            engine.execute(TradeCommand.order("bench-market-1", "bench-user-1", "rest", TradeCommand.Outcome.NO,
                    TradeCommand.Side.BUY, 40, 2));
            assertThat(delta.verify()).isOne();
            scenario.clock.now = java.time.Instant.parse("2100-01-01T00:00:00Z");
            assertThat(delta.verify()).isGreaterThanOrEqualTo(2);
            assertThat(new IncrementalLiquidityProbe(scenario.context, scenario.clock).verify()).isPositive();
            TradingScenario.assertInvariants(scenario.db);
        }
    }

    private static void profile(LiquidityProbe probe, String phase) {
        var times = probe.profile(7, phase);
        System.out.printf("PROFILE %s count=%d begin_ms=%s activity_ms=%s books_ms=%s assembly_ms=%s total_ms=%s%n",
                phase, times.size(), summary(times, LiquidityProbe.Timing::begin),
                summary(times, LiquidityProbe.Timing::activity), summary(times, LiquidityProbe.Timing::books),
                summary(times, LiquidityProbe.Timing::assembly), summary(times, LiquidityProbe.Timing::total));
    }

    private static String summary(List<LiquidityProbe.Timing> times,
                                  java.util.function.ToLongFunction<LiquidityProbe.Timing> field) {
        var samples = new Samples();
        times.forEach(t -> samples.times.add(field.applyAsLong(t)));
        return samples.summary();
    }

    static final class Samples {
        final List<Long> times = new ArrayList<>();
        long elapsed;

        void run(TradingEngine engine, List<TradeCommand> batch, Runnable observer) throws Exception {
            run(engine, batch, observer, Math.min(8, batch.size()));
        }

        void run(TradingEngine engine, List<TradeCommand> batch, Runnable observer, int workers) throws Exception {
            run(engine, batch, observer, workers, null);
        }

        void run(TradingEngine engine, List<TradeCommand> batch, Runnable observer, int workers,
                 SamplingTimings timings) throws Exception {
            var ready = new CountDownLatch(workers);
            var start = new CountDownLatch(1);
            var done = new CountDownLatch(workers);
            var next = new AtomicInteger();
            long[] durations = new long[batch.size()];
            long[] results = new long[batch.size()];
            var finishes = new ArrayList<Future<Long>>();
            try (var pool = Executors.newFixedThreadPool(workers)) {
                try {
                    for (int w = 0; w < workers; w++) finishes.add(pool.submit(() -> {
                        ready.countDown();
                        try {
                            start.await();
                            long end = System.nanoTime();
                            for (int i; (i = next.getAndIncrement()) < batch.size();) {
                                var command = batch.get(i);
                                long before = System.nanoTime();
                                results[i] = timings == null ? engine.execute(command)
                                        : timings.time("order", () -> engine.execute(command));
                                end = System.nanoTime();
                                durations[i] = end - before;
                            }
                            return end;
                        } finally {
                            done.countDown();
                        }
                    }));
                    assertThat(ready.await(10, TimeUnit.SECONDS)).isTrue();
                    long begin = System.nanoTime();
                    start.countDown();
                    if (observer != null) {
                        do observer.run(); while (!done.await(100, TimeUnit.MILLISECONDS));
                    }
                    long last = begin;
                    for (var finish : finishes) last = Math.max(last, finish.get());
                    elapsed += last - begin;
                } finally {
                    pool.shutdownNow();
                }
            }
            if (batch.getFirst().operation() == TradeCommand.Operation.CANCEL) assertThat(results).containsOnly(1L);
            assertThat(engine.execute(batch.getFirst())).isEqualTo(results[0]);
            Arrays.stream(durations).forEach(times::add);
        }

        String summary() {
            if (times.isEmpty()) return "n/a";
            times.sort(Long::compare);
            return String.format(Locale.ROOT, "%.3f/%.3f/%.3f/%.3f",
                    times.stream().mapToLong(Long::longValue).average().orElseThrow() / 1e6,
                    percentile(50), percentile(95), percentile(99));
        }

        double percentile(int p) {
            return times.get((times.size() * p + 99) / 100 - 1) / 1e6;
        }
    }

    @Test
    void summariesUseNearestRank() {
        var samples = new Samples();
        assertThat(samples.summary()).isEqualTo("n/a");
        for (int i = 100; i > 0; i--) samples.times.add(i * 1_000_000L);
        assertThat(samples.summary()).isEqualTo("50.500/50.000/95.000/99.000");
    }
}
