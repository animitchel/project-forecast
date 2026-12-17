package com.projectforecast.web;

import java.sql.SQLException;
import java.time.*;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import static com.projectforecast.web.LiquiditySamplingHealth.State.*;
import static com.projectforecast.web.SamplingCapture.*;
import static org.assertj.core.api.Assertions.assertThat;

class LiquiditySamplingReliabilityTest {
    private static final Instant START = Instant.parse("2026-12-01T00:00:00Z");
    private static final class Time extends Clock {
        Instant now = START;
        public ZoneId getZone() { return ZoneOffset.UTC; }
        public Clock withZone(ZoneId zone) { return Clock.fixed(now, zone); }
        public Instant instant() { return now; }
        MarketLiquidity.Snapshot snapshot() { return new MarketLiquidity.Snapshot(now.atOffset(ZoneOffset.UTC), List.of()); }
    }

    private static RuntimeException fault(String state) {
        return new RuntimeException(new SQLException("private database detail", state));
    }

    @Test
    void retriesUseNewEvidenceAndRetainOnlyTheFailureCategory() {
        var clock = new Time();
        var health = new LiquiditySamplingHealth(clock, true, true);
        assertThat(health.report().state()).isEqualTo(STARTING);
        var writes = new AtomicInteger();
        var result = run(clock, START, true, clock::snapshot, (snapshot, guard) -> {
            if (writes.incrementAndGet() == 1) {
                clock.now = START.plusSeconds(1);
                throw fault("40001");
            }
            guard.run();
            return 2;
        });
        assertThat(result.retries()).isOne();
        assertThat(result.committed()).isTrue();
        assertThat(result.failure()).isEqualTo(Failure.SERIALIZATION);
        health.record(result);
        assertThat(health.report().lastSuccess()).isEqualTo(START.plusSeconds(1));
        assertThat(health.report().state()).isEqualTo(DEGRADED);
        assertThat(health.report().toString()).doesNotContain("private database detail");
        clock.now = START.plusSeconds(306);
        assertThat(health.report().state()).isEqualTo(DELAYED);
    }

    @Test
    void exhaustedAndPermanentFailuresLeaveGapsAndRecoveryDoesNotRewriteThem() {
        var clock = new Time();
        var health = new LiquiditySamplingHealth(clock, true, true);
        var failed = run(clock, START, true, clock::snapshot, (s, guard) -> { throw fault("55P03"); });
        assertThat(failed.retries()).isEqualTo(2);
        assertThat(failed.written()).isZero();
        health.record(failed);
        assertThat(health.report().state()).isEqualTo(GAP);
        for (String state : List.of("08006", "23514", "57014")) {
            var unavailable = run(clock, START, true, () -> { throw fault(state); }, (s, guard) -> 0);
            assertThat(unavailable.retries()).isZero();
            assertThat(unavailable.expected()).isNull();
            assertThat(unavailable.failure()).isEqualTo(switch (state) {
                case "08006" -> Failure.UNAVAILABLE;
                case "57014" -> Failure.QUERY_TIMEOUT;
                default -> Failure.UNEXPECTED;
            });
            health.record(unavailable);
        }
        assertThat(health.report().consecutiveFailures()).isEqualTo(4);
        var success = run(clock, START, true, clock::snapshot, (s, guard) -> 0);
        health.record(success);
        assertThat(health.report().state()).isEqualTo(RECOVERING);
        for (int i = 0; i < 300; i++) health.record(success);
        assertThat(health.report().state()).isEqualTo(HEALTHY);
        assertThat(health.report().cycles()).isEqualTo(288);
        assertThat(health.report().successful()).isEqualTo(288);
        assertThat(health.report().consecutiveFailures()).isZero();
        assertThat(new LiquiditySamplingHealth(clock, false, false).report().state()).isEqualTo(DISABLED);
    }

    @Test
    void neverRetryIntoAnotherBucketOrReplayAnExpiredSchedule() {
        var clock = new Time();
        var first = run(clock, START, true, clock::snapshot, (s, guard) -> {
            clock.now = START.plusSeconds(300);
            throw fault("55P03");
        });
        assertThat(first.retries()).isZero();
        assertThat(first.committed()).isFalse();
        var expired = run(clock, START, true, () -> { throw new AssertionError(); }, (s, guard) -> 0);
        assertThat(expired.failure()).isEqualTo(Failure.EXPIRED);
        var attempts = new AtomicInteger();
        var late = run(clock, clock.now, true, clock::snapshot, (s, guard) -> {
            if (attempts.incrementAndGet() == 1) throw fault("55P03");
            clock.now = START.plusSeconds(600);
            guard.run();
            return 2;
        });
        assertThat(late.committed()).isFalse();
        assertThat(late.written()).isZero();
        assertThat(attempts.get()).isEqualTo(2);
    }

    @Test
    void interruptionStopsBackoff() {
        var clock = new Time();
        try {
            var result = run(clock, START, true, clock::snapshot, (s, guard) -> {
                Thread.currentThread().interrupt();
                throw fault("55P03");
            });
            assertThat(Thread.currentThread().isInterrupted()).isTrue();
            assertThat(result.failure()).isEqualTo(Failure.INTERRUPTED);
            assertThat(result.retries()).isZero();
        } finally {
            Thread.interrupted();
        }
    }
}
