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
            verifyLibrary(context.getBean(RiskHistoryLibrary.class), context.getBean(RiskProfiles.class), alice, bob);
            var fixed = Clock.fixed(Instant.parse("2026-12-20T12:00:00Z"), ZoneOffset.UTC);
            verifyCollectionDays(db, fixed);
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
        var item = second.changes().getFirst();
        var annotation = new RiskVersions.Annotation(0L, true, " Review 10%_now ", " Derby, WEEK, derby ");
        assertThatThrownBy(() -> profiles.annotate(bob, item.id(), annotation)).isInstanceOf(ResponseStatusException.class);
        profiles.annotate(alice, item.id(), annotation);
        var filter = new RiskVersions.Search("10%_NOW", "profile", "CREATE", day, day, null,
                true, true, "week, derby", true, null);
        var found = profiles.search(alice, filter);
        assertThat(found.head()).isEqualTo(first.head());
        assertThat(found.changes()).hasSize(1);
        assertThat(found.changes().getFirst().annotation())
                .isEqualTo(new RiskVersions.Annotation(1L, true, "Review 10%_now", "derby,week"));
        assertThat(profiles.search(bob, new RiskVersions.Search("10%_now", "", "", null, null, null)).changes()).isEmpty();
        for (boolean all : java.util.List.of(true, false)) {
            var tags = new RiskVersions.Search("", "", "", null, null, null, null, null, "DERBY,wee", all, null);
            assertThat(profiles.search(alice, tags).changes()).hasSize(all ? 0 : 1);
        }
        assertThatThrownBy(() -> profiles.annotate(alice, item.id(), annotation))
                .isInstanceOf(ResponseStatusException.class);
        assertThatThrownBy(() -> profiles.annotate(alice, item.id(),
                new RiskVersions.Annotation(1L, false, "", "1,2,3,4,5,6,7,8,9"))).isInstanceOf(ResponseStatusException.class);
        assertThatThrownBy(() -> profiles.annotate(alice, item.id(),
                new RiskVersions.Annotation(1L, false, "x".repeat(1001), ""))).isInstanceOf(ResponseStatusException.class);
        var clear = new RiskVersions.Annotation(1L, false, "", "");
        profiles.annotate(alice, item.id(), clear);
        assertThatThrownBy(() -> profiles.annotate(alice, item.id(), clear)).isInstanceOf(ResponseStatusException.class);
        assertThat(profiles.search(alice, filter).changes()).isEmpty();
        var plain = new RiskVersions.Search("", "", "", null, null, first.nextBefore(), false, false, "", false, null);
        assertThat(profiles.search(alice, plain).changes().getFirst().annotation())
                .isEqualTo(new RiskVersions.Annotation(2L, false, "", ""));
        assertThatThrownBy(() -> profiles.search(alice, new RiskVersions.Search("", "", "", day, day.minusDays(1), null)))
                .isInstanceOf(ResponseStatusException.class);
    }

    private void applyBulk(RiskHistoryLibrary api, Principal user, RiskHistoryLibrary.Batch batch) {
        api.confirm(user, api.review(user, batch));
    }

    private void verifyLibrary(RiskHistoryLibrary api, RiskProfiles profiles, Principal alice, Principal bob) {
        var all = new RiskVersions.Search("", "", "", null, null, null);
        var page = profiles.history(alice, null);
        var items = page.changes().stream().limit(2).sorted(java.util.Comparator.comparing(RiskVersions.Change::id)).toList();
        var picks = items.stream().map(c -> new RiskHistoryLibrary.Pick(c.id(), 0L)).toList();
        assertThat(api.report(alice, all)).hasSize(14);
        var id = api.create(alice, new RiskHistoryLibrary.Create("Finals", null));
        assertThatThrownBy(() -> api.create(alice, new RiskHistoryLibrary.Create(" finals ", null)))
                .isInstanceOf(ResponseStatusException.class);
        var search = new RiskVersions.Search("", "", "", null, null, null, null, null, "", false, id);
        var saved = api.create(alice, new RiskHistoryLibrary.Create("Match days", search));
        assertThat(api.library(bob).filters()).isEmpty();
        assertThatThrownBy(() -> api.delete(bob, "filter", saved)).isInstanceOf(ResponseStatusException.class);
        assertThatThrownBy(() -> api.delete(alice, "collection", id)).isInstanceOf(ResponseStatusException.class);
        assertThat(api.report(alice, search)).isEmpty();
        var add = new RiskHistoryLibrary.Batch(picks, id, null, false);
        assertThatThrownBy(() -> applyBulk(api, bob, add)).isInstanceOf(ResponseStatusException.class);
        var single = new RiskHistoryLibrary.Batch(List.of(picks.getFirst()), id, null, false);
        var history = new BulkActivity.Filter("", null, null, null);
        var outdated = api.review(alice, add);
        assertThat(api.activity(alice, history, false).entries()).isEmpty();
        assertThat(api.report(alice, search)).isEmpty();
        api.confirm(alice, outdated);
        api.undo(alice, api.library(alice).undo().id());
        assertThatThrownBy(() -> api.confirm(alice, outdated)).isInstanceOf(ResponseStatusException.class);
        applyBulk(api, alice, single);
        assertThatThrownBy(() -> api.confirm(alice, outdated)).isInstanceOf(ResponseStatusException.class);
        var mixed = api.review(alice, add);
        assertThat(mixed.rows()).extracting(RiskBulk.Difference::before).containsExactlyInAnyOrder("true", "false");
        assertThatThrownBy(() -> api.confirm(alice, new RiskBulk.Plan(add, "Finals", List.of(), mixed.previous(), mixed.replacesUndo())))
                .isInstanceOf(ResponseStatusException.class);
        api.confirm(alice, mixed);
        var undo = api.library(alice).undo();
        assertThat(undo.rows()).hasSize(1);
        applyBulk(api, alice, add);
        assertThat(api.library(alice).undo()).isEqualTo(undo);
        var mixedActivity = api.activity(alice, history, false).entries();
        assertThat(mixedActivity).hasSize(4);
        assertThat(mixedActivity.getFirst().versions()).containsExactly(mixed.rows().stream()
                .filter(r -> r.before().equals("false")).findFirst().orElseThrow().version());
        assertThat(mixedActivity.getFirst().collectionName()).isEqualTo("Finals");
        assertThat(api.activity(alice, history, true).entries()).allMatch(e -> e.collectionName() == null);
        assertThatThrownBy(() -> api.undo(bob, undo.id())).isInstanceOf(ResponseStatusException.class);
        api.undo(alice, undo.id());
        assertThat(api.report(alice, search)).hasSize(1);
        assertThatThrownBy(() -> api.undo(alice, undo.id())).isInstanceOf(ResponseStatusException.class);
        applyBulk(api, alice, add);
        assertThat(api.library(alice).collections().getFirst().count()).isEqualTo(2);
        assertThat(api.report(alice, api.library(alice).filters().getFirst().criteria())).hasSize(2);
        assertThat(api.report(bob, search)).isEmpty();
        var rename = new RiskHistoryLibrary.Edit("rename", "Finals", "New finals");
        assertThatThrownBy(() -> api.manage(bob, "collection", id, rename)).isInstanceOf(ResponseStatusException.class);
        assertThatThrownBy(() -> api.preview(bob, "filter", saved, null)).isInstanceOf(ResponseStatusException.class);
        assertThat(api.manage(alice, "collection", id, rename)).isEqualTo(id);
        assertThatThrownBy(() -> api.manage(alice, "collection", id, rename)).isInstanceOf(ResponseStatusException.class);
        var copy = api.manage(alice, "collection", id,
                new RiskHistoryLibrary.Edit("duplicate", "New finals", "Independent"));
        assertThat(copy).isNotEqualTo(id);
        var copied = api.analytics(alice, copy, 30).getFirst();
        assertThat(copied.opening()).isEqualTo(2);
        assertThat(copied.operations()).isZero();
        var pair = new RiskHistoryLibrary.Pair(id, copy);
        var snapshot = api.library(alice);
        assertThat(api.compare(alice, pair).rows()).hasSize(2).allMatch(m -> m.left() && m.right());
        assertThat(api.library(alice)).isEqualTo(snapshot);
        assertThatThrownBy(() -> api.compare(bob, pair)).isInstanceOf(ResponseStatusException.class);
        assertThatThrownBy(() -> api.compare(alice, new RiskHistoryLibrary.Pair(copy, copy)))
                .isInstanceOf(ResponseStatusException.class);
        assertThatThrownBy(() -> api.manage(alice, "collection", copy,
                new RiskHistoryLibrary.Edit("rename", "Independent", " new FINALS "))).isInstanceOf(ResponseStatusException.class);
        assertThat(api.manage(alice, "filter", saved, new RiskHistoryLibrary.Edit("rename", "Match days", "Fixtures")))
                .isEqualTo(saved);
        var linked = api.manage(alice, "filter", saved, new RiskHistoryLibrary.Edit("duplicate", "Fixtures", "Linked"));
        assertThat(api.preview(alice, "filter", linked, null).members())
                .isEqualTo(api.preview(alice, "collection", copy, null).members()).hasSize(2);
        var allId = api.create(alice, new RiskHistoryLibrary.Create("Everything", all));
        var first = api.preview(alice, "filter", allId, null);
        assertThat(first.members()).hasSize(10);
        assertThat(api.preview(alice, "filter", allId, first.nextBefore()).members())
                .extracting(RiskHistoryLibrary.Member::version).containsExactly(4L, 3L, 2L, 1L);
        api.delete(alice, "filter", allId);
        var other = profiles.history(bob, null).changes().getFirst();
        var foreign = List.of(picks.getFirst(), new RiskHistoryLibrary.Pick(other.id(), 0L));
        assertThatThrownBy(() -> applyBulk(api, alice, new RiskHistoryLibrary.Batch(foreign, id, null, true)))
                .isInstanceOf(ResponseStatusException.class);
        assertThat(api.report(alice, search)).hasSize(2);
        profiles.annotate(alice, picks.getLast().id(), new RiskVersions.Annotation(0L, true, "Private", "old"));
        assertThatThrownBy(() -> applyBulk(api, alice, new RiskHistoryLibrary.Batch(picks, null, "stale", false)))
                .isInstanceOf(ResponseStatusException.class);
        var fresh = List.of(picks.getFirst(), new RiskHistoryLibrary.Pick(picks.getLast().id(), 1L));
        assertThatThrownBy(() -> applyBulk(api, alice, new RiskHistoryLibrary.Batch(fresh, null, "a,b,c,d,e,f,g,h", false)))
                .isInstanceOf(ResponseStatusException.class);
        applyBulk(api, alice, new RiskHistoryLibrary.Batch(fresh, null, "Team,team", false));
        var tagged = profiles.search(alice, search).changes();
        assertThat(tagged).extracting(c -> c.annotation().tags()).containsExactlyInAnyOrder("team", "old,team");
        applyBulk(api, alice, new RiskHistoryLibrary.Batch(tagged.stream().map(c ->
                new RiskHistoryLibrary.Pick(c.id(), c.annotation().revision())).toList(), null, "TEAM", true));
        assertThat(profiles.search(alice, search).changes()).extracting(RiskVersions.Change::annotation)
                .containsExactlyInAnyOrder(new RiskVersions.Annotation(2L, false, "", ""),
                        new RiskVersions.Annotation(3L, true, "Private", "old"));
        var reverse = api.library(alice).undo();
        api.undo(alice, reverse.id());
        var restored = profiles.search(alice, search).changes();
        assertThat(restored).extracting(RiskVersions.Change::annotation)
                .containsExactlyInAnyOrder(new RiskVersions.Annotation(3L, false, "", "team"),
                        new RiskVersions.Annotation(4L, true, "Private", "old,team"));
        var remove = new RiskHistoryLibrary.Batch(restored.stream().map(c ->
                new RiskHistoryLibrary.Pick(c.id(), c.annotation().revision())).toList(), null, "team", true);
        var plan = api.review(alice, remove);
        api.confirm(alice, plan);
        var stale = api.library(alice).undo();
        profiles.annotate(alice, picks.getLast().id(), new RiskVersions.Annotation(5L, true, "Revised", "own"));
        assertThat(api.library(alice).undo()).isNull();
        assertThatThrownBy(() -> api.undo(alice, stale.id())).isInstanceOf(ResponseStatusException.class);
        assertThatThrownBy(() -> api.confirm(alice, plan)).isInstanceOf(ResponseStatusException.class);
        applyBulk(api, alice, new RiskHistoryLibrary.Batch(picks, id, null, true));
        assertThat(api.report(alice, search)).isEmpty();
        assertThat(api.preview(alice, "filter", linked, null).members()).isEmpty();
        assertThat(api.preview(alice, "collection", copy, null).members()).hasSize(2);
        assertThat(api.compare(alice, pair).rows()).hasSize(2).allMatch(m -> !m.left() && m.right());
        var extra = page.changes().get(2);
        applyBulk(api, alice, new RiskHistoryLibrary.Batch(List.of(picks.getFirst(),
                new RiskHistoryLibrary.Pick(extra.id(), extra.annotation().revision())), id, null, false));
        var comparison = api.compare(alice, pair);
        assertThat(comparison.leftName()).isEqualTo("New finals");
        assertThat(comparison.rightName()).isEqualTo("Independent");
        assertThat(comparison.rows()).extracting(m -> m.member().version()).containsExactly(14L, 13L, 12L);
        assertThat(comparison.rows().stream().filter(m -> m.left() && m.right()).count()).isOne();
        assertThat(comparison.rows().getLast().left()).isTrue();
        assertThat(comparison.rows().getLast().right()).isFalse();
        api.undo(alice, api.library(alice).undo().id());
        api.delete(alice, "collection", copy);
        assertThatThrownBy(() -> api.compare(alice, pair)).isInstanceOf(ResponseStatusException.class);
        api.delete(alice, "filter", linked);
        api.delete(alice, "filter", saved);
        api.delete(alice, "collection", id);
        assertThat(api.library(alice).collections()).isEmpty();
        var recent = api.activity(alice, history, false);
        assertThat(recent.entries()).hasSize(10).allMatch(e -> e.collectionName() == null);
        assertThat(api.activity(alice, new BulkActivity.Filter("", null, null, recent.nextBefore()), false).entries())
                .extracting(BulkActivity.Entry::entry).containsExactly(3L, 2L, 1L);
        assertThat(api.activity(alice, history, true).entries()).hasSize(13);
        assertThat(api.activity(bob, history, true).entries()).isEmpty();
        var undos = new BulkActivity.Filter("ADD_MEMBERS", true, mixedActivity.getFirst().versions().getFirst(), null);
        assertThat(api.activity(alice, undos, false).entries()).extracting(BulkActivity.Entry::original)
                .containsExactly(4L, 1L);
        assertThatThrownBy(() -> api.activity(alice, new BulkActivity.Filter("invalid", null, null, null), false))
                .isInstanceOf(ResponseStatusException.class);
        assertThat(api.library(alice).undo()).isNull();
        verifyTransfers(api, alice, bob, picks, extra);
        assertThat(profiles.history(alice, null).head()).isEqualTo(page.head());
    }

    private void verifyCollectionDays(JdbcClient db, Clock fixed) {
        var id = UUID.randomUUID();
        db.sql("""
                insert into risk_history_collection(trader_id,id,name,tracked_from)
                values ('alice',:id,'Daily','2026-12-01 00:00:00Z')
                """).param("id", id).update();
        db.sql("""
                insert into risk_bulk_activity(trader_id,entry,recorded_at,batch_id,operation,undone,collection_id,versions,additions,notification_mode)
                select 'alice',(select coalesce(max(entry),0) from risk_bulk_activity where trader_id='alice')+n,
                       at_time,gen_random_uuid(),op,false,:id,'[1]'::jsonb,added,case when added is not null then 'BOTH' end
                from (values (1,timestamptz '2026-12-17 22:59Z','ADD_MEMBERS',1),
                             (2,timestamptz '2026-12-17 23:00Z','REMOVE_MEMBERS',0),
                             (3,timestamptz '2026-12-18 23:00Z','ADD_MEMBERS',null)) t(n,at_time,op,added)
                """).param("id", id).update();
        var activity = new BulkActivity(db, fixed);
        var days = activity.analytics("alice", id, 7);
        assertThat(days).hasSize(7);
        assertThat(days.get(3).closing()).isOne();
        assertThat(days.get(4).opening()).isOne();
        assertThat(days.get(4).removals()).isOne();
        assertThat(days.get(5).operations()).isZero();
        assertThat(activity.analytics("alice", id, 30)).hasSize(20);

        var tracking = new CollectionTracking(db, fixed);
        var date = java.time.LocalDate.parse("2026-12-18");
        var daily = new CollectionTracking.Filter(id, null, null, null, date, date, null);
        assertThat(tracking.history("alice", daily).events()).singleElement().satisfies(e -> {
            assertThat(e.removed()).isOne();
            assertThat(e.added()).isZero();
        });
        assertThatThrownBy(() -> tracking.history("alice", new CollectionTracking.Filter(
                id, null, null, null, date, date.minusDays(1), null))).isInstanceOf(ResponseStatusException.class);
        db.sql("update risk_history_collection set alert_mode='BOTH' where trader_id='alice' and id=:id")
                .param("id", id).update();
        tracking.schedule("alice", id, CollectionTracking.Digest.DAILY);
        assertThat(tracking.alerts("alice")).anyMatch(a -> a.id().equals(id) && a.events() == 0);
        tracking.schedule("alice", id, CollectionTracking.Digest.WEEKLY);
        tracking.snooze("alice", id, 1);
        assertThat(tracking.alerts("alice")).anyMatch(a -> a.id().equals(id) && a.events() == 0 && a.snoozedUntil() != null);
        var expired = new CollectionTracking(db, Clock.offset(fixed, java.time.Duration.ofHours(1)));
        assertThat(expired.alerts("alice")).anyMatch(a -> a.id().equals(id) && a.events() == 2 && a.snoozedUntil() == null);
        var monday = new CollectionTracking(db, Clock.offset(fixed, java.time.Duration.ofHours(11)));
        assertThat(monday.alerts("alice")).anyMatch(a -> a.id().equals(id) && a.events() == 0);
        db.sql("""
                insert into risk_bulk_activity(trader_id,entry,recorded_at,batch_id,operation,undone,
                                               collection_id,versions,additions,notification_mode)
                select 'alice',(select max(entry) from risk_bulk_activity where trader_id='alice')+n,
                       timestamptz '2026-12-20 11:00Z',gen_random_uuid(),'ADD_MEMBERS',false,:id,'[1]'::jsonb,1,'BOTH'
                from generate_series(1,11) n
                """).param("id", id).update();
        var first = tracking.history("alice", new CollectionTracking.Filter(id, null, null, null, null, null, null));
        assertThat(first.events()).hasSize(10);
        var last = tracking.history("alice", new CollectionTracking.Filter(id, null, null, null, null, null, first.next()));
        assertThat(last.events()).hasSize(3).allMatch(e -> e.entry() < first.next());
        assertThat(last.next()).isNull();
        assertThat(first.summary()).isEqualTo(new CollectionTracking.Summary(13, 13, 0, 12, 1, 3));
        assertThat(last.summary()).isEqualTo(first.summary());
        assertThat(tracking.report("alice", daily)).containsExactly(
                new CollectionTracking.ReportRow("2026-12-18 00:00:00", false, 0, 1, true));
        var all = new CollectionTracking.Filter(id, null, null, null, null, null, null);
        assertThat(tracking.report("alice", all)).hasSize(13);
        assertThat(tracking.report("bob", all)).isEmpty();
        assertThatThrownBy(() -> tracking.report("alice", new CollectionTracking.Filter(
                id, null, null, null, null, null, first.next()))).isInstanceOf(ResponseStatusException.class);
        db.sql("""
                insert into risk_bulk_activity(trader_id,entry,recorded_at,batch_id,operation,undone,
                                               collection_id,versions,additions,notification_mode)
                select 'alice',(select max(entry) from risk_bulk_activity where trader_id='alice')+n,
                       timestamptz '2026-12-21 11:00Z',gen_random_uuid(),'ADD_MEMBERS',false,:id,'[1]'::jsonb,1,'BOTH'
                from generate_series(1,988) n
                """).param("id", id).update();
        assertThat(tracking.history("alice", all).summary().total()).isEqualTo(1001);
        assertThatThrownBy(() -> tracking.report("alice", all)).isInstanceOfSatisfying(
                ResponseStatusException.class, e -> assertThat(e.getStatusCode().value()).isEqualTo(413));
        assertThat(tracking.report("alice", new CollectionTracking.Filter(id, CollectionTracking.Direction.ADDITIONS,
                null, null, null, null, null))).hasSize(1000);
    }

    private void verifyTransfers(RiskHistoryLibrary api, Principal alice, Principal bob,
                                 List<RiskHistoryLibrary.Pick> picks, RiskVersions.Change extra) {
        var left = api.create(alice, new RiskHistoryLibrary.Create("Source", null));
        var right = api.create(alice, new RiskHistoryLibrary.Create("Target", null));
        var pair = new RiskHistoryLibrary.Pair(left, right);
        assertThat(api.analytics(alice, right, 7).getFirst().closing()).isZero();
        assertThatThrownBy(() -> api.analytics(bob, right, 7)).isInstanceOf(ResponseStatusException.class);
        assertThatThrownBy(() -> api.analytics(alice, right, 8)).isInstanceOf(ResponseStatusException.class);
        var sync = new RiskHistoryLibrary.Transfer(pair, RiskHistoryLibrary.Mode.SYNC);
        var merge = new RiskHistoryLibrary.Transfer(pair, RiskHistoryLibrary.Mode.MERGE);
        assertThatThrownBy(() -> api.previewTransfer(bob, sync)).isInstanceOf(ResponseStatusException.class);
        assertThatThrownBy(() -> api.previewTransfer(alice, new RiskHistoryLibrary.Transfer(
                new RiskHistoryLibrary.Pair(left, left), RiskHistoryLibrary.Mode.MERGE))).isInstanceOf(ResponseStatusException.class);
        applyBulk(api, alice, new RiskHistoryLibrary.Batch(picks, right, null, false));
        var empty = api.previewTransfer(alice, sync);
        assertThatThrownBy(() -> api.transfer(alice, new RiskHistoryLibrary.Confirmation(empty, false)))
                .isInstanceOf(ResponseStatusException.class);
        api.transfer(alice, new RiskHistoryLibrary.Confirmation(empty, true));
        assertThat(api.compare(alice, pair).rows()).isEmpty();
        api.undo(alice, api.library(alice).undo().id());
        applyBulk(api, alice, new RiskHistoryLibrary.Batch(List.of(picks.getFirst(),
                new RiskHistoryLibrary.Pick(extra.id(), 0L)), left, null, false));
        var initial = api.compare(alice, pair);
        var shortcut = new CollectionTracking.Save(left, right, initial.through());
        assertThatThrownBy(() -> api.saveShortcut(bob, shortcut)).isInstanceOf(ResponseStatusException.class);
        api.saveShortcut(alice, shortcut);
        assertThatThrownBy(() -> api.saveShortcut(alice, shortcut)).isInstanceOf(ResponseStatusException.class);
        var saved = api.shortcuts(alice).getFirst();
        assertThat(api.shortcuts(bob)).isEmpty();
        assertThatThrownBy(() -> api.removeShortcut(bob, saved.id())).isInstanceOf(ResponseStatusException.class);
        var additions = new CollectionTracking.Preference(CollectionTracking.Mode.ADDITIONS);
        assertThatThrownBy(() -> api.configureAlert(bob, right, additions)).isInstanceOf(ResponseStatusException.class);
        api.configureAlert(alice, right, additions);
        assertThat(api.alerts(alice)).allMatch(a -> a.added() == 0 && a.removed() == 0);
        var before = api.library(alice);
        var old = api.previewTransfer(alice, sync);
        var combine = new RiskHistoryLibrary.Confirmation(api.previewTransfer(alice, merge), false);
        assertThat(api.library(alice)).isEqualTo(before);
        assertThatThrownBy(() -> api.transfer(bob, combine)).isInstanceOf(ResponseStatusException.class);
        api.transfer(alice, combine);
        assertThat(api.compare(alice, pair).rows()).hasSize(3).allMatch(RiskHistoryLibrary.Membership::right);
        var merged = api.library(alice).undo();
        var mergeCursor = new CollectionTracking.Cursor(api.compare(alice, pair).through());
        assertThat(api.shortcuts(alice).getFirst().addedB()).isOne();
        api.configureAlert(alice, right, additions);
        assertThat(api.alerts(alice)).anyMatch(a -> a.id().equals(right) && a.added() == 1);
        assertThat(merged.rows()).hasSize(1);
        api.transfer(alice, new RiskHistoryLibrary.Confirmation(api.previewTransfer(alice, merge), false));
        assertThat(api.library(alice).undo()).isEqualTo(merged);
        assertThatThrownBy(() -> api.transfer(alice, new RiskHistoryLibrary.Confirmation(old, true)))
                .isInstanceOf(ResponseStatusException.class);
        api.undo(alice, merged.id());
        var restored = api.compare(alice, pair);
        assertThat(restored.rows()).isEqualTo(initial.rows());
        assertThat(restored.leftName()).isEqualTo(initial.leftName());
        assertThat(restored.rightName()).isEqualTo(initial.rightName());
        assertThat(restored.through()).isGreaterThan(mergeCursor.through());
        assertThat(api.alerts(alice)).allMatch(a -> a.removed() == 0);
        api.reviewShortcut(alice, saved.id(), mergeCursor);
        api.reviewShortcut(alice, saved.id(), new CollectionTracking.Cursor(initial.through()));
        assertThat(api.shortcuts(alice).getFirst().addedB()).isZero();
        assertThat(api.shortcuts(alice).getFirst().removedB()).isOne();
        assertThatThrownBy(() -> api.reviewShortcut(alice, saved.id(), new CollectionTracking.Cursor(Long.MAX_VALUE)))
                .isInstanceOf(ResponseStatusException.class);
        api.configureAlert(alice, right, new CollectionTracking.Preference(CollectionTracking.Mode.BOTH));
        assertThatThrownBy(() -> api.transfer(alice, combine)).isInstanceOf(ResponseStatusException.class);
        var current = api.previewTransfer(alice, sync);
        var forged = new RiskHistoryLibrary.TransferPlan(sync, current.sourceName(), current.targetName(),
                List.of(), current.generation(), current.replacesUndo());
        assertThatThrownBy(() -> api.transfer(alice, new RiskHistoryLibrary.Confirmation(forged, true)))
                .isInstanceOf(ResponseStatusException.class);
        var prior = api.analytics(alice, right, 7).getLast();
        api.transfer(alice, new RiskHistoryLibrary.Confirmation(current, true));
        var synced = api.analytics(alice, right, 7).getLast();
        assertThat(synced.additions()).isEqualTo(prior.additions() + 1);
        assertThat(synced.removals()).isEqualTo(prior.removals() + 1);
        assertThat(api.compare(alice, pair).rows()).hasSize(2).allMatch(r -> r.left() && r.right());
        var receipt = api.library(alice).undo();
        assertThat(receipt.rows()).hasSize(2);
        var alert = api.alerts(alice).stream().filter(a -> a.id().equals(right)).findFirst().orElseThrow();
        assertThat(alert.added()).isOne();
        assertThat(alert.removed()).isOne();
        assertThat(api.shortcuts(alice).getFirst().removedB()).isEqualTo(2);
        api.delete(alice, "collection", left);
        assertThat(api.shortcuts(alice)).isEmpty();
        var history = new CollectionTracking.Filter(right, null, null, null, null, null, null);
        assertThatThrownBy(() -> api.alertHistory(bob, history)).isInstanceOf(ResponseStatusException.class);
        assertThatThrownBy(() -> api.snooze(bob, right, new CollectionTracking.Snooze(1))).isInstanceOf(ResponseStatusException.class);
        assertThatThrownBy(() -> api.snooze(alice, right, new CollectionTracking.Snooze(-1))).isInstanceOf(ResponseStatusException.class);
        api.schedule(alice, right, new CollectionTracking.Schedule(CollectionTracking.Digest.DAILY));
        api.snooze(alice, right, new CollectionTracking.Snooze(24));
        api.undo(alice, receipt.id());
        assertThat(api.alerts(alice)).anyMatch(a -> a.id().equals(right) && a.added() == 0 && a.events() == 0);
        assertThat(api.alertHistory(alice, history).events()).hasSize(3);
        api.snooze(alice, right, new CollectionTracking.Snooze(0));
        api.acknowledgeAlert(alice, right, new CollectionTracking.Cursor(alert.through()));
        assertThat(api.alerts(alice)).anyMatch(a -> a.id().equals(right) && a.added() == 1 && a.removed() == 1);
        assertThat(api.alerts(alice)).anyMatch(a -> a.id().equals(right) && a.events() == 3
                && a.digestAdded() == 3 && a.digestRemoved() == 2);
        var changes = new CollectionTracking.Filter(right, CollectionTracking.Direction.REMOVALS, true, true, null, null, null);
        assertThat(api.alertHistory(alice, changes).events()).hasSize(1);
        assertThat(api.alertHistory(alice, changes).summary()).isEqualTo(new CollectionTracking.Summary(1, 1, 1, 1, 1, 1));
        assertThatThrownBy(() -> api.alertReport(bob, changes)).isInstanceOf(ResponseStatusException.class);
        assertThat(api.alertReport(alice, changes)).hasSize(1);
        assertThat(api.library(alice).undo()).isNull();
        var reversed = api.analytics(alice, right, 7).getLast();
        assertThat(reversed.undos()).isEqualTo(synced.undos() + 1);
        assertThat(reversed.additions()).isEqualTo(synced.additions() + 1);
        assertThat(reversed.removals()).isEqualTo(synced.removals() + 1);
        assertThat(api.preview(alice, "collection", right, null).members())
                .isEqualTo(initial.rows().stream().filter(RiskHistoryLibrary.Membership::right)
                        .map(RiskHistoryLibrary.Membership::member).toList());
        assertThat(api.activity(alice, new BulkActivity.Filter("SYNC_MEMBERS", true, null, null), false).entries())
                .hasSize(2).allMatch(e -> e.versions().size() == 2);
        api.delete(alice, "collection", right);
    }
}
