package com.projectforecast.web;

import java.time.OffsetDateTime;
import java.util.List;

import org.junit.jupiter.api.Test;

import com.projectforecast.web.LiquidityHistory.Sample;
import static com.projectforecast.web.LiquidityHealth.State.*;
import static org.assertj.core.api.Assertions.assertThat;

class LiquidityHealthTest {
    private static final OffsetDateTime NOW = OffsetDateTime.parse("2026-12-13T12:00:00Z");

    private static Sample sample(int minutesAgo, int spread, int buys, int sells) {
        return new Sample(NOW.minusMinutes(minutesAgo), false, 0, 0, 0,
                buys == 0 ? null : 45, sells == 0 ? null : 45 + spread, buys, sells);
    }

    private static LiquidityHealth.State repeated(int spread, int buys, int sells) {
        return LiquidityHealth.assess(List.of(sample(10, spread, buys, sells), sample(5, spread, buys, sells),
                sample(0, spread, buys, sells)), NOW, false).state();
    }

    @Test
    void spreadAndDepthBoundariesApplyToBothSides() {
        assertThat(repeated(4, 5, 5)).isEqualTo(HEALTHY);
        assertThat(repeated(5, 5, 5)).isEqualTo(LIMITED);
        assertThat(repeated(4, 4, 5)).isEqualTo(LIMITED);
        assertThat(repeated(9, 5, 2)).isEqualTo(LIMITED);
        assertThat(repeated(10, 5, 5)).isEqualTo(LOW);
        assertThat(repeated(4, 5, 1)).isEqualTo(LOW);
        assertThat(repeated(4, 1, 5)).isEqualTo(LOW);
        assertThat(repeated(4, 0, 0)).isEqualTo(EMPTY);
        assertThat(repeated(4, 5, 0)).isEqualTo(ONE_SIDED);
        assertThat(repeated(4, 0, 5)).isEqualTo(ONE_SIDED);
    }

    @Test
    void missingReversedOrStaleEvidenceCannotEstablishPersistence() {
        var last = sample(0, 4, 0, 5);
        var prior = sample(5, 4, 0, 5);
        for (var earlier : List.of(sample(15, 4, 0, 5), sample(10, 4, 5, 0), sample(10, 4, 5, 5))) {
            assertThat(LiquidityHealth.assess(List.of(earlier, prior, last), NOW, false).state()).isEqualTo(INSUFFICIENT);
        }
        var rows = List.of(sample(10, 4, 0, 5), prior, last);
        assertThat(LiquidityHealth.assess(rows, NOW.plusSeconds(301), false).state()).isEqualTo(INSUFFICIENT);
        assertThat(LiquidityHealth.assess(rows, NOW, true).state()).isEqualTo(CLOSED);
        assertThat(LiquidityHealth.assess(List.of(), NOW, false).state()).isEqualTo(INSUFFICIENT);
    }
}
