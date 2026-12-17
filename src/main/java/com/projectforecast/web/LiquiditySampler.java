package com.projectforecast.web;

import java.time.Clock;
import java.time.Instant;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import jakarta.annotation.PreDestroy;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.annotation.Profile;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

@Component
@Profile("local-web")
@ConditionalOnProperty(name = "forecast.liquidity-sampling", matchIfMissing = true)
final class LiquiditySampler {
    private final LiquidityAlerts alerts;
    private final LiquidityHistory history;
    private final LiquiditySamplingHealth health;
    private final Clock clock;
    private final java.util.concurrent.ScheduledExecutorService worker =
            Executors.newSingleThreadScheduledExecutor(Thread.ofPlatform().daemon().name("liquidity-sampler").factory());

    LiquiditySampler(LiquidityHistory history, LiquidityAlerts alerts, LiquiditySamplingHealth health, Clock clock) {
        this.alerts = alerts;
        this.history = history;
        this.health = health;
        this.clock = clock;
    }

    @EventListener(ApplicationReadyEvent.class)
    void start() {
        // The executor follows elapsed time. A wall-clock correction must not expire every future tick.
        long first = System.nanoTime();
        worker.scheduleAtFixedRate(new Runnable() {
            private long scheduled = first;
            @Override public void run() {
                long late = Math.max(0, System.nanoTime() - scheduled);
                scheduled += TimeUnit.SECONDS.toNanos(LiquidityHistory.SECONDS);
                sample(clock.instant().minusNanos(late));
            }
        }, 0, LiquidityHistory.SECONDS, TimeUnit.SECONDS);
    }

    void sample(Instant due) {
        var result = SamplingCapture.run(clock, due, health.retriesEnabled(), history::snapshot, history::persist);
        health.record(result);
        if (!result.committed()) {
            System.getLogger(LiquiditySampler.class.getName()).log(System.Logger.Level.WARNING,
                    "Liquidity capture failed ({0}). Skipping alert scan.", result.failure());
            return;
        }
        try {
            if (alerts.enabled()) alerts.scan();
        } catch (RuntimeException failure) {
            System.getLogger(LiquiditySampler.class.getName()).log(System.Logger.Level.WARNING,
                    "Liquidity alert scan failed. Previous episodes retained.");
        }
    }

    @PreDestroy
    void stop() {
        worker.shutdownNow();
    }
}
