package com.projectforecast.web;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;

import com.projectforecast.web.LiquidityHistory.Sample;

import org.junit.jupiter.api.Test;

import com.projectforecast.web.LiquidityAlerts.Evidence;
import com.projectforecast.web.LiquidityAlerts.Rules;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class LiquidityCalibrationTest {
    record Example(String scenario, boolean material, int units, int cost) {}
    record Counts(int hits, int falseAlarms, int misses, int quiet) {}

    private Counts score(String kind, Rules rules, List<Example> examples) {
        int hits = 0, falseAlarms = 0, misses = 0, quiet = 0;
        for (var e : examples) {
            var evidence = new Evidence("fixture", "YES", "BUY", kind,
                    BigDecimal.valueOf(e.units()), BigDecimal.valueOf(e.cost()));
            if (evidence.triggers(rules)) {
                if (e.material()) hits++;
                else falseAlarms++;
            } else if (e.material()) misses++;
            else quiet++;
        }
        return new Counts(hits, falseAlarms, misses, quiet);
    }

    @Test
    void compareThresholdsWithFixedLabels() {
        var defaults = new Rules(5, 3, 5);
        var alternate = new Rules(3, 2, 10);
        var sweeps = List.of(new Example("large impact", true, 5, 15),
                new Example("small sweep", true, 4, 15), new Example("distributed cost", true, 6, 12),
                new Example("minor impact", false, 5, 10), new Example("flat price", false, 7, 0));
        var pulls = List.of(new Example("last ask", true, 5, 0), new Example("split 3+2", true, 3, 0),
                new Example("instant replacement", false, 5, 0), new Example("deep book", false, 3, 0));
        var waits = List.of(new Example("urgent", true, 300, 0), new Example("delayed", true, 600, 0),
                new Example("parked", false, 360, 0), new Example("new", false, 299, 0));
        assertThat(score("SLIPPAGE", defaults, sweeps)).isEqualTo(new Counts(1, 0, 2, 2));
        assertThat(score("SLIPPAGE", alternate, sweeps)).isEqualTo(new Counts(3, 1, 0, 1));
        assertThat(score("WITHDRAWAL", defaults, pulls)).isEqualTo(new Counts(1, 1, 1, 1));
        assertThat(score("WITHDRAWAL", alternate, pulls)).isEqualTo(new Counts(2, 2, 0, 0));
        assertThat(score("WAITING", defaults, waits)).isEqualTo(new Counts(2, 1, 0, 1));
        assertThat(score("WAITING", alternate, waits)).isEqualTo(new Counts(1, 0, 1, 2));
        assertThatThrownBy(() -> new Rules(0, 3, 5)).isInstanceOf(IllegalArgumentException.class);
    }

    private static final OffsetDateTime NOW = OffsetDateTime.parse("2026-12-14T12:00:00Z");

    private Sample quote(int ago, Integer bid, Integer ask) {
        return new Sample(NOW.minusMinutes(ago), false, 0, 0, 0,
                bid, ask, bid == null ? 0 : 5, ask == null ? 0 : 5);
    }

    private boolean shortage(List<Sample> rows, int minutesSinceFirstOrder, boolean ongoing) {
        var view = new LiquidityHistory.History(NOW.toEpochSecond() / 300, 300, rows,
                LiquidityHealth.assess(rows, NOW, false));
        return LiquidityAlerts.shortage(view, NOW.minusMinutes(minutesSinceFirstOrder), ongoing);
    }

    @Test
    void distinguishIdleBooksAndInterruptedObservations() {
        var empty = List.of(quote(10, null, null), quote(5, null, null), quote(0, null, null));
        var wide = List.of(quote(10, 30, 50), quote(5, 30, 50), quote(0, 30, 50));
        var mixed = List.of(quote(10, 30, null), quote(5, null, null), quote(0, 30, null));
        var gap = List.of(quote(15, 30, null), quote(10, 30, null), quote(0, 30, null));
        var recovery = List.of(quote(10, 40, 41), quote(5, 40, 41), quote(0, 40, 41));
        assertThat(shortage(empty, 1, false)).isFalse();
        assertThat(shortage(empty, 11, false)).isTrue();
        assertThat(shortage(wide, 11, false)).isTrue();
        // No offers throughout, but the book changes category and the streak is missed.
        assertThat(shortage(mixed, 11, false)).isFalse();
        assertThat(shortage(gap, 20, false)).isFalse();
        assertThat(shortage(gap, 20, true)).isTrue();
        assertThat(shortage(recovery, 20, true)).isFalse();
    }
}
