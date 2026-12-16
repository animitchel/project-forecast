package com.projectforecast.web;

import java.time.Clock;
import java.time.Instant;
import java.util.ArrayDeque;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Profile;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import static com.projectforecast.web.SamplingCapture.Result;

/** Bounded process diagnostics. The database history remains authoritative for observed buckets. */
@RestController
@Profile("local-web")
final class LiquiditySamplingHealth {
    enum State { DISABLED, STARTING, HEALTHY, DELAYED, DEGRADED, GAP, RECOVERING }
    record Report(State state, Instant asOf, int intervalSeconds, boolean retriesEnabled, Result latest, Instant lastSuccess,
                  Result latestFailure, int cycles, int successful, int recovered, int consecutiveFailures) {}

    private final Clock clock;
    private final boolean enabled;
    private final boolean retry;
    private final ArrayDeque<Result> recent = new ArrayDeque<>();
    private Instant lastSuccess;
    private Result latestFailure;
    private int consecutiveFailures;

    LiquiditySamplingHealth(Clock clock, @Value("${forecast.liquidity-sampling:true}") boolean enabled,
                            @Value("${forecast.liquidity-retry:false}") boolean retry) {
        this.clock = clock;
        this.enabled = enabled;
        this.retry = retry;
    }

    boolean retriesEnabled() { return retry; }

    synchronized void record(Result result) {
        recent.addFirst(result);
        if (recent.size() > 288) recent.removeLast();
        if (result.failure() != null) latestFailure = result;
        if (result.committed()) {
            consecutiveFailures = 0;
            if (result.written() > 0) lastSuccess = result.observedAt();
        } else {
            consecutiveFailures++;
        }
    }

    private State state(Instant now) {
        if (!enabled) return State.DISABLED;
        var last = recent.peekFirst();
        if (last == null) return State.STARTING;
        if (!last.committed()) return State.GAP;
        if (now.isAfter(last.scheduledAt().plusSeconds(LiquidityHistory.SECONDS + 5))
                || last.startedAt().isAfter(last.scheduledAt().plusSeconds(5))) return State.DELAYED;
        if (last.retries() > 0) return State.DEGRADED;
        var it = recent.iterator();
        it.next();
        return it.hasNext() && !it.next().committed() ? State.RECOVERING : State.HEALTHY;
    }

    @GetMapping("/api/staff/market-liquidity/sampling")
    public synchronized Report report() {
        var now = clock.instant();
        int successful = 0;
        int recovered = 0;
        for (var r : recent) if (r.committed()) {
            successful++;
            if (r.retries() > 0) recovered++;
        }
        return new Report(state(now), now, LiquidityHistory.SECONDS, retry, recent.peekFirst(), lastSuccess,
                latestFailure, recent.size(), successful, recovered, consecutiveFailures);
    }
}
