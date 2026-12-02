package com.projectforecast;

import java.time.Clock;
import java.time.OffsetDateTime;

import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.jdbc.core.simple.JdbcClient;

import static com.projectforecast.TradeCommand.Operation.MINT;
import static com.projectforecast.TradeCommand.Outcome.YES;
import static com.projectforecast.TradeCommand.Side.BUY;
import static com.projectforecast.TradeCommand.Side.SELL;

@SpringBootApplication
public class ForecastApplication {
    public static void main(String[] args) {
        var context = SpringApplication.run(ForecastApplication.class, args);
        if (!context.getEnvironment().matchesProfiles("local-web")) {
            context.close();
        }
    }

    @Bean
    Clock tradingClock() {
        return Clock.systemUTC();
    }

    @Bean
    @ConditionalOnProperty(name = "forecast.demo", havingValue = "true")
    ApplicationRunner demo(TradingEngine engine, JdbcClient db) {
        return args -> {
            String market = "fictional-final";
            engine.execute(TradeCommand.pairs(market, "alice", MINT, "demo-mint", 1));
            engine.execute(TradeCommand.order(market, "alice", "demo-sell", YES, SELL, 60, 1));
            long bid = engine.execute(TradeCommand.order(market, "bob", "demo-buy", YES, BUY, 70, 2));
            long cancelled = engine.execute(TradeCommand.cancel(market, "bob", "demo-cancel", bid));

            System.out.println("Virtual-credit demo: Alice minted one pair, and Bob bought YES at 60 credits.");
            System.out.println("Unfilled shares cancelled: " + cancelled);
            db.sql("""
                    select id, balance from credit_account
                    where id like 'available/%' or id like 'reserved/%' or id = 'collateral/fictional-final'
                    order by id
                    """).query((row, index) -> row.getString("id") + ": " + row.getLong("balance"))
                    .list().forEach(System.out::println);
        };
    }

    @Bean
    @ConditionalOnProperty(name = "forecast.close-expired", havingValue = "true")
    ApplicationRunner closeExpired(TradingEngine engine, JdbcClient db, Clock clock) {
        return args -> {
            var expired = db.sql("""
                    select id from market
                    where publication_state = 'OPEN' and not closed and closes_at <= :now order by id
                    """)
                    .param("now", OffsetDateTime.now(clock)).query(String.class).list();
            for (String id : expired) {
                engine.execute(TradeCommand.close(id, "scheduled-close"));
            }
        };
    }
}
