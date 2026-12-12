package com.projectforecast.web;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class CredentialLimitsTest {
    @Test
    void boundsSubjectsUnknownAttemptsAndResetsTheWholeWindow() {
        var budget = new CredentialLimits.Budget(2, 2, 3);
        var first = Clock.fixed(Instant.ofEpochSecond(59), ZoneOffset.UTC);
        var next = Clock.fixed(Instant.ofEpochSecond(60), ZoneOffset.UTC);
        for (int i = 0; i < 3; i++) assertThat(budget.allow(first, null)).isTrue();
        for (int i = 0; i < 100; i++) assertThat(budget.allow(first, null)).isFalse();
        assertThat(budget.allow(first, "alice")).isTrue();
        assertThat(budget.allow(first, "alice")).isTrue();
        assertThat(budget.allow(first, "alice")).isFalse();
        assertThat(budget.allow(first, "bob")).isTrue();
        for (int i = 0; i < 100; i++) assertThat(budget.allow(first, "extra-" + i)).isFalse();
        assertThat(budget.allow(first, "bob")).isTrue();
        assertThat(budget.allow(next, "new-subject")).isTrue();
        assertThat(budget.allow(next, "alice")).isTrue();
        assertThat(budget.allow(next, null)).isTrue();
    }
}
