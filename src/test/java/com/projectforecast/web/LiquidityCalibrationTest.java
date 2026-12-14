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
    record Example(String scenario, boolean material, int units, int cost, int largest, int before, int after, Integer gap) {
        Example(String name, boolean material, int units, int cost) {
            this(name, material, units, cost, 0, 0, 0, null);
        }
    }
    record Counts(int hits, int falseAlarms, int misses, int quiet) {}

    private Counts score(String kind, Rules rules, List<Example> examples, boolean baseline) {
        int hits = 0, falseAlarms = 0, misses = 0, quiet = 0;
        for (var e : examples) {
            var evidence = new Evidence("fixture", "YES", "BUY", kind,
                    BigDecimal.valueOf(e.units()), BigDecimal.valueOf(e.cost()),
                    BigDecimal.valueOf(e.before()), BigDecimal.valueOf(e.after()), e.gap());
            boolean previous = switch (kind) {
                case "SLIPPAGE" -> e.units() >= rules.shares() && e.cost() >= rules.credits() * e.units();
                case "WITHDRAWAL" -> e.largest() >= rules.shares();
                case "WAITING" -> e.units() >= 60 * rules.minutes();
                default -> throw new IllegalArgumentException(kind);
            };
            if (baseline ? previous : evidence.triggers(rules)) {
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
        var pulls = List.of(new Example("last ask", true, 5, 0, 5, 5, 0, null),
                new Example("split 3+2", true, 5, 0, 3, 5, 0, null),
                new Example("instant replacement", false, 5, 0, 5, 5, 5, null),
                new Example("deep book", false, 3, 0, 3, 50, 47, null));
        var waits = List.of(new Example("urgent", true, 300, 0), new Example("delayed", true, 600, 0),
                new Example("parked", false, 360, 0), new Example("new", false, 299, 0));
        assertThat(score("SLIPPAGE", defaults, sweeps, true)).isEqualTo(new Counts(1, 0, 2, 2));
        assertThat(score("SLIPPAGE", alternate, sweeps, true)).isEqualTo(new Counts(3, 1, 0, 1));
        assertThat(score("WITHDRAWAL", defaults, pulls, true)).isEqualTo(new Counts(1, 1, 1, 1));
        assertThat(score("WITHDRAWAL", alternate, pulls, true)).isEqualTo(new Counts(2, 2, 0, 0));
        assertThat(score("WAITING", defaults, waits, true)).isEqualTo(new Counts(2, 1, 0, 1));
        assertThat(score("WAITING", alternate, waits, true)).isEqualTo(new Counts(1, 0, 1, 2));
        assertThat(score("SLIPPAGE", defaults, sweeps, false)).isEqualTo(new Counts(2, 0, 1, 2));
        assertThat(score("WITHDRAWAL", defaults, pulls, false)).isEqualTo(new Counts(2, 0, 0, 2));
        assertThat(score("WAITING", defaults, waits, false)).isEqualTo(new Counts(2, 1, 0, 1));

        var quotes = List.of(new Example("near", true, 300, 0, 0, 0, 0, 4),
                new Example("distant", false, 300, 0, 0, 0, 0, 5));
        assertThat(score("WAITING", defaults, quotes, true)).isEqualTo(new Counts(1, 1, 0, 0));
        assertThat(score("WAITING", defaults, quotes, false)).isEqualTo(new Counts(1, 0, 0, 1));
        var depth = List.of(new Example("deep", false, 5, 0, 5, 11, 6, null),
                new Example("half", true, 5, 0, 5, 10, 5, null),
                new Example("partial replacement", false, 6, 0, 6, 6, 2, null));
        assertThat(score("WITHDRAWAL", defaults, depth, true)).isEqualTo(new Counts(1, 2, 0, 0));
        assertThat(score("WITHDRAWAL", defaults, depth, false)).isEqualTo(new Counts(1, 0, 0, 2));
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
        return LiquidityAlerts.shortageReason(view, NOW.minusMinutes(minutesSinceFirstOrder), ongoing) != null;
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
        assertThat(shortage(mixed, 11, false)).isTrue();
        assertThat(shortage(List.of(quote(10, null, 40), quote(5, null, null), quote(0, null, 41)), 11, false)).isTrue();
        assertThat(shortage(List.of(quote(10, null, 40), quote(5, null, null), quote(0, 30, null)), 11, false)).isFalse();
        assertThat(shortage(mixed, 9, false)).isFalse();
        assertThat(shortage(List.of(quote(10, 30, null), quote(5, 30, null), quote(0, 30, null)), 11, false)).isTrue();
        assertThat(shortage(gap, 20, false)).isFalse();
        assertThat(shortage(gap, 20, true)).isTrue();
        assertThat(shortage(recovery, 20, false)).isFalse();
        assertThat(shortage(recovery, 20, true)).isFalse();
    }
}
