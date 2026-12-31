package com.projectforecast.web;

import com.projectforecast.ForecastApplication;
import com.projectforecast.IsolatedSchemas;
import com.projectforecast.TradeCommand;
import com.projectforecast.TradingEngine;
import java.math.BigDecimal;
import java.nio.file.Path;
import java.security.Principal;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.web.server.ResponseStatusException;

import static com.projectforecast.TradeCommand.Outcome.YES;
import static com.projectforecast.TradeCommand.Side.BUY;
import static com.projectforecast.TradeCommand.Side.SELL;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ExposureMonitorTest {
    @TempDir Path directory;

    @Test
    void recordsOneEpisodePerThresholdAndAcknowledgesRecoveriesIndependently() {
        String schema = "test_" + UUID.randomUUID().toString().replace("-", "");
        var context = new SpringApplicationBuilder(ForecastApplication.class).profiles("local-web")
                .run("--spring.flyway.schemas=" + schema, "--spring.datasource.hikari.schema=" + schema,
                        "--forecast.accounts-file=" + directory.resolve("accounts.properties"),
                        "--server.port=0", "--forecast.notifications.smtp-port=0", "--forecast.notifications.push=false",
                        "--forecast.notification-start=PT1H", "--spring.main.banner-mode=off", "--logging.level.root=ERROR");
        try {
            var engine = context.getBean(TradingEngine.class);
            var risk = context.getBean(PortfolioRiskApi.class);
            var monitor = context.getBean(ExposureMonitor.class);
            Principal bob = () -> "bob";
            Principal alice = () -> "alice";
            String market = "fictional-final";
            var limits = new PortfolioRiskApi.LimitInput(BigDecimal.valueOf(100), BigDecimal.valueOf(100), BigDecimal.ONE);
            risk.saveLimits(bob, limits);
            engine.execute(TradeCommand.pairs(market, "alice", TradeCommand.Operation.MINT, "mint", 1));
            engine.execute(TradeCommand.order(market, "alice", "ask", YES, SELL, 55, 1));
            monitor.sample();
            assertThat(risk.breaches(bob)).isEmpty();
            engine.execute(TradeCommand.order(market, "bob", "bid", YES, BUY, 55, 1));
            CompletableFuture.allOf(CompletableFuture.runAsync(monitor::sample),
                    CompletableFuture.runAsync(monitor::sample)).join();
            var active = risk.breaches(bob);
            assertThat(active).extracting(PortfolioRiskApi.Breach::scope).containsExactlyInAnyOrder("MARKET","CATEGORY","TOTAL");
            assertThat(risk.breaches(alice)).isEmpty();
            var id = active.getFirst().id();
            assertThatThrownBy(() -> risk.acknowledge(alice, id, "breach")).isInstanceOf(ResponseStatusException.class);
            assertThatThrownBy(() -> risk.acknowledge(bob, id, "recovery")).isInstanceOf(ResponseStatusException.class);
            risk.acknowledge(bob, id, "breach");
            var ack = risk.breaches(bob).getFirst().acknowledgedAt();
            assertThat(ack).isNotNull();
            risk.acknowledge(bob, id, "breach");
            risk.saveLimits(bob, limits);
            engine.execute(TradeCommand.order(market, "bob", "resell", YES, SELL, 55, 1));
            monitor.sample();
            assertThat(risk.breaches(bob)).hasSize(3).allMatch(b -> b.endedAt() == null);
            engine.execute(TradeCommand.order(market, "alice", "rebuy", YES, BUY, 55, 1));
            monitor.sample();
            monitor.sample();
            assertThat(risk.breaches(bob)).hasSize(3).allMatch(b -> "RECOVERED".equals(b.reason())
                    && "0".equals(b.endTotal()) && b.recoveryAckAt() == null);
            risk.acknowledge(bob, id, "breach");
            assertThat(risk.breaches(bob).getFirst().recoveryAckAt()).isNull();
            risk.acknowledge(bob, id, "recovery");
            var recovered = risk.breaches(bob).getFirst();
            assertThat(recovered.acknowledgedAt()).isEqualTo(ack);
            assertThat(recovered.recoveryAckAt()).isNotNull();
            engine.execute(TradeCommand.order(market, "alice", "again", YES, SELL, 55, 1));
            engine.execute(TradeCommand.order(market, "bob", "again", YES, BUY, 55, 1));
            monitor.sample();
            assertThat(risk.breaches(bob)).hasSize(6).filteredOn(b -> b.endedAt() == null)
                    .hasSize(3).allMatch(b -> b.acknowledgedAt() == null);
            risk.saveLimits(bob, new PortfolioRiskApi.LimitInput(BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.TEN));
            assertThat(risk.breaches(bob)).extracting(PortfolioRiskApi.Breach::reason)
                    .containsExactlyInAnyOrder("DISABLED","DISABLED","CHANGED","RECOVERED","RECOVERED","RECOVERED");
        } finally {
            IsolatedSchemas.close(context, schema);
        }
    }
}
