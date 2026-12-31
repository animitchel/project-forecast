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
            verifySearch(context.getBean(RiskProfiles.class), db, bob, alice);
            var fixed = Clock.fixed(Instant.parse("2026-12-20T12:00:00Z"), ZoneOffset.UTC);
            var report = new PortfolioRiskApi(db, fixed, context.getBean(ExchangeReadModel.class), monitor, context.getBean(RiskVersions.class));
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
        var snapshot = profiles.comparison(bob);
        assertThat(snapshot.current()).isEqualTo(initial);
        assertThat(snapshot.saved()).containsExactly(saved);
        assertThat(snapshot.history()).isEqualTo(risk.history(bob));
        var separate = profiles.comparison(alice);
        assertThat(separate.saved()).isEmpty();
        assertThat(separate.history()).isEqualTo(risk.history(alice));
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
        var checkpoint = profiles.history(bob, null);
        assertThat(checkpoint.changes().getFirst().action()).isEqualTo("CREATE");
        assertThat(checkpoint.changes().getFirst().after()).isEqualTo(initial);
        assertThat(checkpoint.nextBefore()).isNotNull();
        assertThat(profiles.history(bob, checkpoint.nextBefore()).changes()).allMatch(c -> c.version() < checkpoint.nextBefore());
        var replacement = new RiskProfiles.Batch(initial, defaults, List.of(category));
        var next = profiles.apply(bob, replacement);
        assertThat(next.rules()).hasSize(1);
        assertThat(next.totalShares()).isOne();
        assertThatThrownBy(() -> profiles.apply(bob, replacement)).isInstanceOf(ResponseStatusException.class);
        assertThat(profiles.profiles(bob).getFirst().limits()).isEqualTo(initial);
        var batch = profiles.history(bob, null).changes().getFirst();
        assertThat(batch.action()).isEqualTo("BATCH");
        assertThat(batch.version()).isEqualTo(checkpoint.head() + 1);
        assertThat(batch.before()).isEqualTo(initial);
        profiles.update(bob, saved.id(), new RiskProfiles.Update(next, initial));
        profiles.update(bob, saved.id(), new RiskProfiles.Update(next, next));
        var updated = profiles.history(bob, null).changes().getFirst();
        assertThat(updated.version()).isEqualTo(batch.version() + 1);
        assertThat(updated.action()).isEqualTo("UPDATE");
        var revert = new RiskProfiles.Restore("before", updated.version(), next);
        assertThatThrownBy(() -> profiles.restore(alice, updated.id(), revert)).isInstanceOf(ResponseStatusException.class);
        profiles.restore(bob, updated.id(), revert);
        assertThat(profiles.profiles(bob)).containsExactly(saved);
        assertThat(risk.limits(bob)).isEqualTo(next);
        assertThatThrownBy(() -> profiles.restore(bob, updated.id(), revert)).isInstanceOf(ResponseStatusException.class);
        profiles.delete(bob, saved.id());
        var deleted = profiles.history(bob, null).changes().getFirst();
        assertThat(deleted.action()).isEqualTo("DELETE");
        profiles.restore(bob, deleted.id(), new RiskProfiles.Restore("before", deleted.version(), null));
        assertThat(profiles.profiles(bob)).containsExactly(saved);
        profiles.restore(bob, batch.id(), new RiskProfiles.Restore("before", deleted.version() + 1, next));
        assertThat(risk.limits(bob)).isEqualTo(initial);
        var rollback = profiles.history(bob, null).changes().getFirst();
        assertThat(rollback.sourceVersion()).isEqualTo(batch.version());
        assertThat(rollback.sourceSide()).isEqualTo("before");
        assertThat(rollback.after()).isEqualTo(initial);
        profiles.restore(bob, batch.id(), new RiskProfiles.Restore("after", rollback.version(), initial));
        assertThat(profiles.history(alice, null).changes()).isEmpty();
        profiles.delete(bob, saved.id());
        assertThat(profiles.profiles(bob)).isEmpty();
        assertThat(risk.limits(bob)).isEqualTo(next);
    }

    private void verifySearch(RiskProfiles profiles, JdbcClient db, Principal bob, Principal alice) {
        var names = new RiskVersions.Search("weeKend", "profile", "CREATE", null, null, null);
        assertThat(profiles.search(bob, names).changes()).hasSize(1);
        assertThat(profiles.search(alice, names).changes()).isEmpty();
        assertThat(profiles.search(bob, new RiskVersions.Search("river foxes", "live", "BATCH", null, null, null))
                .changes()).hasSize(1); // Only the previous snapshot includes the market.
        db.sql("""
                insert into risk_settings_change(id,trader_id,version,recorded_at,action,profile_id,profile_name,resulting_settings)
                select gen_random_uuid(),'alice',n,timestamptz '2026-10-31 23:00:00+00' + (n-2)*interval '2 hours',
                       'CREATE',gen_random_uuid(),'100%_literal',resulting_settings
                from generate_series(1,14) n cross join risk_settings_change where trader_id='bob' and action='CREATE'
                """).update();
        var day = java.time.LocalDate.of(2026, 11, 1);
        var first = profiles.search(alice, new RiskVersions.Search("%_", "profile", "", day, day, null));
        assertThat(first.changes()).hasSize(10);
        assertThat(first.changes().getFirst().version()).isEqualTo(13);
        var second = profiles.search(alice, new RiskVersions.Search("%_", "profile", "", day, day, first.nextBefore()));
        assertThat(second.changes()).extracting(RiskVersions.Change::version).containsExactly(3L, 2L);
        assertThat(profiles.search(alice, new RiskVersions.Search("4", "", "", null, null, null)).changes())
                .extracting(RiskVersions.Change::version).containsExactly(4L);
        assertThat(profiles.search(bob, new RiskVersions.Search("%_", "", "", null, null, null)).changes()).isEmpty();
        assertThatThrownBy(() -> profiles.search(alice, new RiskVersions.Search("", "", "", day, day.minusDays(1), null)))
                .isInstanceOf(ResponseStatusException.class);
    }
}
