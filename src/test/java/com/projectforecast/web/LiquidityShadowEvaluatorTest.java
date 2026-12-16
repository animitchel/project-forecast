package com.projectforecast.web;

import org.junit.jupiter.api.Test;
import static com.projectforecast.web.LiquidityShadowEvaluator.*;
import static com.projectforecast.web.LiquidityShadowEvaluator.Method.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

class LiquidityShadowEvaluatorTest {
    @Test
    void operatorSessionsRejectShadowOnlyPatterns() {
        assertThat(RehearsalBook.operatorPlan(RehearsalBook.generate(58))).hasSize(40);
        assertThatIllegalArgumentException().isThrownBy(() ->
                RehearsalBook.operatorPlan("book-100,YES,LADDER,30,6,4\n"));
    }

    private static Evidence sweep(long units, long cost) {
        return new Evidence("book-100", "YES", 1200, 0, false, 0, 0, 0, units, cost, null, null, 0);
    }

    @Test
    void exactCostBoundaries() {
        assertThat(sweep(0, 0).sweep(AVERAGE)).isFalse();
        assertThat(sweep(5, 14).sweep(TOTAL)).isFalse();
        assertThat(sweep(5, 15).sweep(TOTAL)).isTrue();
        assertThat(sweep(4, 12).sweep(AVERAGE)).isTrue();
        assertThat(sweep(10, 29).sweep(AVERAGE)).isFalse();
        assertThat(sweep(10, 20).sweep(SIZE)).isTrue();
        assertThat(sweep(10, 19).sweep(SIZE)).isFalse();
        assertThat(sweep(6, 14).sweep(SIZE)).isFalse();
    }

    private static Evidence pull(long prior, long remaining, int age) {
        return new Evidence("book-100", "NO", 900, age, true, prior, remaining, prior, 0, 0, 42, null, 0);
    }

    @Test
    void countExecutableSharesEvenAtUnchangedAggregateDepth() {
        assertThat(pull(10, 5, 0).loss()).isTrue();
        assertThat(pull(11, 6, 0).loss()).isFalse();
        assertThat(pull(8, 4, 0).loss()).isFalse();
        assertThat(pull(10, 10, 0).loss()).isFalse();
    }

    @Test
    void missingSamplesDoNotProveWithdrawalOrLiquidityRecovery() {
        assertThat(pull(0, 0, 301).coverage()).isEqualTo(Coverage.INDETERMINATE);
        assertThat(pull(0, 0, 301).loss()).isFalse();
        assertThat(pull(10, 0, 300).coverage()).isEqualTo(Coverage.GAP);
        assertThat(pull(10, 0, 301).coverage()).isEqualTo(Coverage.RECOVERABLE);
        assertThat(pull(10, 0, 0).coverage()).isEqualTo(Coverage.RECOVERED);
        assertThat(pull(10, 0, 0).loss()).isTrue();
    }

    private static Evidence waiting(Integer ask, int seconds, int fills) {
        return new Evidence("book-100", "YES", 1200, 0, false, 0, 0, 10, fills, 0, 40, ask, seconds);
    }

    @Test
    void requireContextWithoutInferringIntentFromBidPrice() {
        assertThat(waiting(null, 300, 0).contextualWait()).isFalse();
        assertThat(waiting(null, 300, 1).contextualWait()).isTrue();
        assertThat(waiting(44, 300, 0).contextualWait()).isTrue();
        assertThat(waiting(45, 300, 0).contextualWait()).isFalse();
        assertThat(waiting(44, 299, 1).contextualWait()).isFalse();
    }
}
