package com.projectforecast.web;

import com.projectforecast.ForecastApplication;
import com.projectforecast.IsolatedSchemas;
import com.projectforecast.TradeCommand;
import com.projectforecast.TradingEngine;
import java.math.BigDecimal;
import java.nio.file.Path;
import java.security.Principal;
import java.util.UUID;
import java.util.List;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import org.springframework.jdbc.core.simple.JdbcClient;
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
            var stats = risk.analytics(bob, 7);
            assertThat(stats.summary().episodes()).isEqualTo(6);
            assertThat(stats.summary().recovered()).isEqualTo(3);
            assertThat(stats.summary().disabled()).isEqualTo(2);
            assertThat(stats.summary().changed()).isOne();
            assertThat(stats.summary().averageSeconds()).isNotNull();
            assertThat(stats.subjects()).hasSize(3).allMatch(m -> m.episodes() == 2);
            assertThat(stats.days()).hasSize(7);
            assertThat(stats.days().stream().mapToLong(PortfolioRiskApi.Metrics::episodes).sum()).isEqualTo(6);
            assertThat(risk.analytics(alice, 30).summary().episodes()).isZero();
            assertThatThrownBy(() -> risk.analytics(bob, 8)).isInstanceOf(ResponseStatusException.class);
            verifyOverrides(engine, risk, monitor, bob, alice, market);
            verifyProfiles(context.getBean(RiskProfiles.class), risk, bob, alice);
            var db = context.getBean(JdbcClient.class);
            var fixed = Clock.fixed(Instant.parse("2026-12-20T12:00:00Z"), ZoneOffset.UTC);
            var report = new PortfolioRiskApi(db, fixed, context.getBean(ExchangeReadModel.class), monitor);
            db.sql("""
                    insert into exposure_breach
                      (id,trader_id,scope,subject,label,threshold,amount,total,detected_at,ended_at,reason,end_amount,end_total)
                    select gen_random_uuid(),'alice','MARKET',n::text,'Same label',50,1,2,at_time,
                           at_time+interval '2 minutes','RECOVERED',0,1
                    from (select n, timestamptz '2026-12-13 23:00:00+00' + n * interval '1 second' as at_time
                          from generate_series(-1,50) n) samples
                    """).update();
            assertThat(risk.breaches(alice)).hasSize(52); // Unread recoveries are retained.
            db.sql("update exposure_breach set recovery_ack_at=ended_at where trader_id='alice'").update();
            assertThat(risk.breaches(alice)).hasSize(50);
            var week = report.analytics(alice, 7);
            assertThat(week.days().getFirst().episodes()).isEqualTo(51);
            assertThat(week.summary().averageSeconds()).isEqualTo(120L);
            assertThat(week.summary().longestSeconds()).isEqualTo(120L);
            assertThat(week.subjects()).hasSize(51);
            assertThat(report.analytics(alice, 30).summary().episodes()).isEqualTo(52);
        } finally {
            IsolatedSchemas.close(context, schema);
        }
    }

    private void verifyOverrides(TradingEngine engine, PortfolioRiskApi risk, ExposureMonitor monitor,
                                 Principal bob, Principal alice, String market) {
        risk.saveLimits(bob, new PortfolioRiskApi.LimitInput(BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO));
        var custom = new PortfolioRiskApi.RuleInput("MARKET", market, BigDecimal.valueOf(75), false, true);
        risk.saveRule(bob, custom);
        risk.saveRule(bob, custom);
        assertThat(risk.limits(alice).rules()).isEmpty();
        assertThat(risk.limits(bob).rules()).hasSize(1);
        var episode = risk.breaches(bob).getFirst();
        assertThat(episode.threshold()).isEqualTo(75);
        assertThat(episode.notifyBreach()).isFalse();
        assertThatThrownBy(() -> risk.acknowledge(bob, episode.id(), "breach")).isInstanceOf(ResponseStatusException.class);
        risk.saveRule(bob, new PortfolioRiskApi.RuleInput("MARKET", market, BigDecimal.valueOf(75), true, false));
        assertThat(risk.breaches(bob).getFirst()).isEqualTo(episode);
        engine.execute(TradeCommand.order(market, "bob", "exit", YES, SELL, 55, 1));
        engine.execute(TradeCommand.order(market, "alice", "exit", YES, BUY, 55, 1));
        monitor.sample();
        var recovered = risk.breaches(bob).stream().filter(b -> b.id().equals(episode.id())).findFirst().orElseThrow();
        assertThat(recovered.reason()).isEqualTo("RECOVERED");
        assertThat(recovered.notifyRecovery()).isFalse();
        engine.execute(TradeCommand.order(market, "alice", "return", YES, SELL, 55, 1));
        engine.execute(TradeCommand.order(market, "bob", "return", YES, BUY, 55, 1));
        monitor.sample();
        assertThat(risk.breaches(bob).getFirst().notifyBreach()).isTrue();
        risk.saveRule(bob, new PortfolioRiskApi.RuleInput("CATEGORY", "SPORTS", BigDecimal.TEN, true, true));
        assertThat(risk.breaches(bob)).filteredOn(b -> b.endedAt() == null).hasSize(2);
        risk.saveRule(bob, new PortfolioRiskApi.RuleInput("MARKET", "", null, false, false));
        risk.saveLimits(bob, new PortfolioRiskApi.LimitInput(BigDecimal.valueOf(40), BigDecimal.ZERO, BigDecimal.ZERO));
        risk.removeRule(bob, new PortfolioRiskApi.RuleKey("MARKET", market));
        assertThat(risk.breaches(bob)).filteredOn(b -> b.endedAt() == null && b.scope().equals("MARKET"))
                .singleElement().satisfies(b -> {
                    assertThat(b.threshold()).isEqualTo(40);
                    assertThat(b.notifyBreach()).isFalse();
                });
        risk.saveRule(bob, new PortfolioRiskApi.RuleInput("MARKET", market, BigDecimal.ZERO, true, true));
        assertThat(risk.breaches(bob)).filteredOn(b -> b.endedAt() == null).singleElement()
                .satisfies(b -> assertThat(b.scope()).isEqualTo("CATEGORY"));
    }

    private void verifyProfiles(RiskProfiles profiles, PortfolioRiskApi risk, Principal bob, Principal alice) {
        var initial = risk.limits(bob);
        var history = risk.breaches(bob);
        profiles.save(bob, new RiskProfiles.Snapshot("Weekend", initial));
        assertThat(profiles.profiles(alice)).isEmpty();
        var saved = profiles.profiles(bob).getFirst();
        assertThat(saved.limits()).isEqualTo(initial);
        assertThatThrownBy(() -> profiles.delete(alice, saved.id())).isInstanceOf(ResponseStatusException.class);
        assertThatThrownBy(() -> profiles.save(bob, new RiskProfiles.Snapshot(" weekend ", initial)))
                .isInstanceOf(ResponseStatusException.class);
        var defaults = new PortfolioRiskApi.LimitInput(BigDecimal.TEN, BigDecimal.ZERO, BigDecimal.ONE);
        var category = new PortfolioRiskApi.RuleInput("CATEGORY", "SPORTS", null, true, false);
        var invalid = new PortfolioRiskApi.RuleInput("MARKET", "not-published", BigDecimal.ONE, true, true);
        assertThatThrownBy(() -> profiles.apply(bob, new RiskProfiles.Batch(initial, defaults, List.of(category, invalid))))
                .isInstanceOf(ResponseStatusException.class);
        assertThatThrownBy(() -> profiles.apply(bob, new RiskProfiles.Batch(initial, defaults, List.of(category, category))))
                .isInstanceOf(ResponseStatusException.class);
        assertThat(risk.limits(bob)).isEqualTo(initial);
        assertThat(risk.breaches(bob)).isEqualTo(history);
        var replacement = new RiskProfiles.Batch(initial, defaults, List.of(category));
        var next = profiles.apply(bob, replacement);
        assertThat(next.rules()).hasSize(1);
        assertThat(next.totalShares()).isOne();
        assertThatThrownBy(() -> profiles.apply(bob, replacement)).isInstanceOf(ResponseStatusException.class);
        assertThat(profiles.profiles(bob).getFirst().limits()).isEqualTo(initial);
        profiles.delete(bob, saved.id());
        assertThat(profiles.profiles(bob)).isEmpty();
        assertThat(risk.limits(bob)).isEqualTo(next);
    }
}
