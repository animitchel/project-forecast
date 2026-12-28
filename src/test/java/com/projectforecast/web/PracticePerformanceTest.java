package com.projectforecast.web;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;

import static com.projectforecast.web.PracticePerformance.*;
import static org.assertj.core.api.Assertions.assertThat;

class PracticePerformanceTest {
    private final LocalDate today = LocalDate.of(2026, 12, 27);

    @Test
    void countsDistinctDaysAndKeepsPersonalHistoryPrivate() {
        var picks = List.of(new Pick("a", today.minusDays(1), true), new Pick("a", today.minusDays(1), false),
                new Pick("a", today.minusDays(4), true), new Pick("a", today.minusDays(5), null));
        assertThat(calculate("a", false, today, picks))
                .isEqualTo(new PracticePerformance(false, 1, 2, List.of(), List.of()));
        var expired = calculate("a", true, today.plusDays(1), picks);
        assertThat(expired.current()).isZero();
        assertThat(expired.best()).isEqualTo(2);
        assertThat(expired.streaks()).isEmpty();
    }

    @Test
    void ranksEqualFractionsTogetherAndSkipsPendingPicks() {
        var picks = new ArrayList<Pick>();
        for (var name : List.of("b", "a", "c", "d")) {
            picks.add(new Pick(name, today, null));
            picks.add(new Pick(name, today.minusDays(1), true));
            picks.add(new Pick(name, today, false));
            if (!name.equals("d")) picks.add(new Pick(name, today, !name.equals("c")));
        }
        picks.addAll(List.copyOf(picks).stream().filter(p -> p.name().equals("b")).toList());
        var result = calculate("a", true, today, picks);
        assertThat(result.accuracy()).containsExactly(new Score("a", 2, 3, 1),
                new Score("b", 4, 6, 1), new Score("c", 1, 3, 3));
        assertThat(result.streaks()).hasSize(4).allMatch(s -> s.rank() == 1 && s.points() == 2);
    }
}
