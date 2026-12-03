package com.projectforecast.web;

import com.projectforecast.Settlement;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Profile;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
@Profile("local-web")
class SettlementWorker {
    private static final Logger LOG = LoggerFactory.getLogger(SettlementWorker.class);
    private final Settlement settlement;

    SettlementWorker(Settlement settlement) {
        this.settlement = settlement;
    }

    @Scheduled(fixedDelayString = "${forecast.settlement-delay:PT2S}", initialDelayString = "${forecast.settlement-delay:PT2S}")
    void run() {
        for (String market : settlement.pendingMarkets()) {
            try {
                settlement.process(market, 100);
            } catch (RuntimeException error) {
                // Ledger and evidence details belong in the database, not logs.
                LOG.warn("Settlement transaction failed for {} ({}) and remains queued", market,
                        error.getClass().getSimpleName());
            }
        }
    }
}
