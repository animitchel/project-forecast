package com.projectforecast;

import com.projectforecast.web.ExecutionProbe;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import static com.projectforecast.TradeCommand.Operation.MINT;
import static com.projectforecast.TradeCommand.Outcome.YES;
import static com.projectforecast.TradeCommand.Side.BUY;
import static com.projectforecast.TradeCommand.Side.SELL;
import static org.assertj.core.api.Assertions.assertThat;

class ExecutionBenchmarkTest {
    private static final String MARKET = "fictional-final";

    @Test
    @Timeout(value = 23, unit = TimeUnit.MINUTES)
    void executionHistory() {
        var checkpoints = "execution".equals(System.getenv("FORECAST_BENCHMARK"))
                ? List.of(10000, 50000, 100000) : List.of(100);
        var timings = new ArrayList<String>();
        try (var scenario = new TradingScenario()) {
            var probe = new ExecutionProbe(scenario.context, scenario.clock);
            scenario.engine.execute(TradeCommand.pairs(MARKET, "alice", MINT, "stock", 5));
            int orders = 0;
            for (int checkpoint : checkpoints) {
                while (orders < checkpoint) {
                    cycle(scenario, orders);
                    orders += 5;
                }
                assertThat(scenario.db.sql("select count(*) from trade_order where market_id = :id")
                        .param("id", MARKET).query(Long.class).single()).isEqualTo(checkpoint);
                timings.add(probe.measure(MARKET, checkpoint));
                TradingScenario.assertInvariants(scenario.db);
            }
            try (var replay = new TradingScenario()) {
                scenario.assertReplay(replay, false);
            }
        }
        timings.forEach(System.out::println);
    }

    private static void cycle(TradingScenario scenario, int index) {
        // Reuse five backed shares. Each trader pays and receives exactly 210 credits.
        for (var command : List.of(
                TradeCommand.order(MARKET, "bob", "bid-" + index, YES, BUY, 42, 5),
                TradeCommand.order(MARKET, "alice", "sell-" + index, YES, SELL, 42, 5),
                TradeCommand.order(MARKET, "bob", "low-" + index, YES, SELL, 39, 2),
                TradeCommand.order(MARKET, "bob", "high-" + index, YES, SELL, 44, 3),
                TradeCommand.order(MARKET, "alice", "sweep-" + index, YES, BUY, 44, 5))) {
            scenario.clock.now = scenario.clock.now.plusSeconds(1);
            scenario.engine.execute(command);
        }
    }
}
