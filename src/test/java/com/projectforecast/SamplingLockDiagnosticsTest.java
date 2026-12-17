package com.projectforecast;

import com.projectforecast.web.ComparisonWriter;
import com.projectforecast.web.IncrementalLiquidityProbe;
import java.util.List;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class SamplingLockDiagnosticsTest {
    private List<String> rows(TradingScenario s) {
        return s.db.sql("select row_to_json(t)::text from liquidity_sample t order by market_id, outcome")
                .query(String.class).list();
    }

    @Test
    void writersPreserveAtomicityContentsAndFirstObservation() {
        List<String> expected = null;
        for (var writer : ComparisonWriter.values()) {
            var timings = new SamplingTimings();
            try (var s = new TradingScenario(timings)) {
                var load = LiquidityWorkload.balanced(4, 8, 2, false);
                load.seed(s);
                load.mint(s.engine);
                var commands = load.phases().getFirst();
                timings.time("order", () -> s.engine.execute(commands.getFirst()));
                var probe = new IncrementalLiquidityProbe(s.context, s.clock);
                assertThatThrownBy(() -> probe.persist(writer, timings, () -> {
                    throw new IllegalStateException("guard");
                })).isInstanceOf(IllegalStateException.class).hasMessage("guard");
                assertThat(rows(s)).isEmpty();
                var trial = probe.compareWriter(writer, timings, false);
                assertThat(trial.committed()).isTrue();
                var first = rows(s);
                assertThat(first).hasSize(trial.rows()).hasSizeGreaterThanOrEqualTo(4);
                if (expected == null) expected = first;
                assertThat(first).isEqualTo(expected);
                s.engine.execute(commands.get(1));
                s.clock.now = s.clock.now.plusSeconds(1);
                assertThat(probe.persist(writer, timings, () -> {})).isZero();
                assertThat(rows(s)).isEqualTo(first);
                s.clock.now = s.clock.now.plusSeconds(86400);
                assertThat(probe.persist(writer, timings, () -> {})).isEqualTo(first.size());
                assertThat(rows(s)).hasSameSizeAs(first).doesNotContainAnyElementsOf(first);
                TradingScenario.assertInvariants(s.db);
                timings.verifyOrders(1);
                timings.verifyWrites(3, 1);
            }
        }
    }
}
