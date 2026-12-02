package com.projectforecast.web;

import java.time.Clock;
import java.time.OffsetDateTime;

import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;

import com.projectforecast.TradeCommand;
import com.projectforecast.TradingEngine;

@Configuration
@Profile("local-web")
@EnableScheduling
class MarketCutoff {
    private final JdbcClient db;
    private final TradingEngine engine;
    private final Clock clock;

    MarketCutoff(JdbcClient db, TradingEngine engine, Clock clock) {
        this.db = db;
        this.engine = engine;
        this.clock = clock;
    }

    @Scheduled(fixedDelayString = "${forecast.cutoff-delay:PT5S}")
    void releaseExpiredOrders() {
        var expired = db.sql("""
                select id from market
                where publication_state = 'OPEN' and not closed and closes_at <= :now order by id
                """)
                .param("now", OffsetDateTime.now(clock)).query(String.class).list();
        for (String market : expired) {
            engine.execute(TradeCommand.close(market, "scheduled-close"));
        }
    }
}
