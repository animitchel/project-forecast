package com.projectforecast.web;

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
    private final java.util.concurrent.ScheduledExecutorService worker =
            Executors.newSingleThreadScheduledExecutor(Thread.ofPlatform().daemon().name("liquidity-sampler").factory());

    LiquiditySampler(LiquidityHistory history, LiquidityAlerts alerts) {
        this.alerts = alerts;
        this.history = history;
    }

    @EventListener(ApplicationReadyEvent.class)
    void start() {
        worker.scheduleAtFixedRate(() -> {
            try {
                history.capture();
            } catch (RuntimeException failure) {
                System.getLogger(LiquiditySampler.class.getName()).log(System.Logger.Level.WARNING,
                        "Liquidity sample failed. The missing observation will remain a gap.");
                return;
            }
            try {
                if (alerts.enabled()) alerts.scan();
            } catch (RuntimeException failure) {
                System.getLogger(LiquiditySampler.class.getName()).log(System.Logger.Level.WARNING,
                        "Liquidity alert scan failed. Previous episodes retained.");
            }
        }, 0, 5, TimeUnit.MINUTES);
    }

    @PreDestroy
    void stop() {
        worker.shutdownNow();
    }
}
