package com.projectforecast.web;

import com.projectforecast.ForecastApplication;
import com.projectforecast.IsolatedSchemas;
import com.projectforecast.TradeCommand;
import com.projectforecast.TradingEngine;
import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.io.PrintWriter;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.nio.file.Path;
import java.util.List;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.jdbc.core.simple.JdbcClient;
import static org.assertj.core.api.Assertions.assertThat;

class NotificationsTest {
    @TempDir Path directory;

    @Test
    void samplesOnceAndBoundsDeliveryAttempts() throws Exception {
        String schema = "test_" + UUID.randomUUID().toString().replace("-", "");
        var context = new SpringApplicationBuilder(ForecastApplication.class).profiles("local-web")
                .run("--spring.flyway.schemas=" + schema, "--spring.datasource.hikari.schema=" + schema,
                        "--forecast.accounts-file=" + directory.resolve("accounts.properties"),
                        "--server.port=0", "--forecast.notifications.smtp-port=0", "--forecast.notifications.push=false",
                        "--forecast.notification-start=PT1H", "--spring.main.banner-mode=off", "--logging.level.root=ERROR");
        try {
            var db = context.getBean(JdbcClient.class);
            var engine = context.getBean(TradingEngine.class);
            var sampler = context.getBean(NotificationSampler.class);
            var api = context.getBean(NotificationApi.class);
            var risk = context.getBean(PortfolioRiskApi.class);
            var queue = context.getBean(NotificationQueue.class);
            var delivery = new NotificationDelivery(db, queue, 1025, false, directory.resolve("accounts.properties"));
            var enabled = new NotificationApi(db, delivery);
            String market = "fictional-final";
            db.sql("insert into watched_market(trader_id,market_id,saved) values ('bob','fictional-final',true)").update();
            sampler.sample();
            engine.execute(TradeCommand.pairs(market,"alice", TradeCommand.Operation.MINT,"mint",2));
            engine.execute(TradeCommand.order(market,"alice","ask", TradeCommand.Outcome.YES,TradeCommand.Side.SELL,60,1));
            sampler.sample();
            sampler.sample();
            assertThat(api.inbox(() -> "bob").entries()).singleElement().satisfies(n ->
                    assertThat(n.message()).isEqualTo("YES ask — → 60"));
            assertThat(api.inbox(() -> "alice").entries()).isEmpty();
            var observations = api.history(() -> "bob", market);
            assertThat(observations).hasSize(2);
            assertThat(observations.getFirst().seriesStart()).isTrue();
            assertThat(observations.getFirst().yes()).isNull();
            assertThat(observations.getLast().yes()).isEqualTo(60);
            assertThat(api.history(() -> "alice", market)).isEmpty();
            assertThat(api.report(() -> "alice")).isEmpty();
            assertThat(api.report(() -> "bob")).containsOnlyKeys(market).containsEntry(market, observations);
            enabled.settings(() -> "bob", new NotificationApi.Settings(5,15,true));
            var localSampler = new NotificationSampler(db, java.time.Clock.systemUTC(), delivery);
            engine.execute(TradeCommand.order(market,"alice","lower",TradeCommand.Outcome.YES,TradeCommand.Side.SELL,55,1));
            localSampler.sample();
            var held = queue.claim(Instant.now(), true, false);
            api.snooze(() -> "bob", new NotificationApi.Snooze(market, 15));
            assertThat(queue.stillEligible(held, Instant.now())).isFalse();
            queue.defer(held);
            assertThat(queue.claim(Instant.now(), true, false)).isNull();
            assertThat(enabled.inbox(() -> "bob").entries().getFirst().email().state()).isEqualTo("Snoozed");
            assertThat(enabled.inbox(() -> "bob").entries().getFirst().email().attempts()).isZero();
            api.snooze(() -> "bob", new NotificationApi.Snooze(market, 0));
            for (int attempt = 0; attempt < 3; attempt++) {
                var job = queue.claim(Instant.now(), true, false);
                assertThat(job.rows().getFirst().message()).isEqualTo("YES ask 60 → 55");
                assertThat(job.email()).isTrue();
                queue.failed(job);
                var channel = api.inbox(() -> "bob").entries().getFirst().email();
                assertThat(channel.attempts()).isEqualTo(attempt + 1);
                assertThat(channel.state()).isEqualTo(attempt == 2 ? "Failed" : "Unavailable");
                assertThat(queue.claim(Instant.now(), true, false)).isNull();
                db.sql("update market_notification set retry_at=now()").update();
            }
            assertThat(queue.claim(Instant.now(), true, false)).isNull();
            db.sql("update market_notification set email_left=3").update();
            enabled.settings(() -> "bob", new NotificationApi.Settings(0,0,false));
            assertThat(queue.claim(Instant.now(), true, false)).isNull();
            assertThat(api.inbox(() -> "bob").entries()).hasSize(2);
            enabled.settings(() -> "bob", new NotificationApi.Settings(0,0,true,true,"22:00","07:00","06:00"));
            db.sql("""
                    update notification_settings set push_endpoint='https://fcm.googleapis.com/fcm/send/fixture'
                    where trader_id='bob'
                    """).update();
            db.sql("delete from market_notification where trader_id='bob'").update();
            db.sql("""
                    insert into market_notification(trader_id,market_id,kinds,message,email_left,push_left,
                        occurred_at,retry_at,push_retry_at)
                    select 'bob','fictional-final','Prices',message,3,3,
                        '2026-12-28 22:30:00Z','2026-12-28 22:30:00Z','2026-12-28 22:30:00Z'
                    from (values ('YES ask — → 60'),('YES ask 60 → 55')) prices(message)
                    """).update();
            var release = Instant.parse("2026-12-29T06:00:00Z");
            assertThat(queue.claim(release.minusSeconds(1), true, true)).isNull();
            db.sql("update watched_market set snoozed_until='2026-12-29 06:00:30Z' where trader_id='bob'").update();
            assertThat(queue.claim(release, true, true)).isNull();
            release = release.plusSeconds(30);
            var digest = queue.claim(release, true, true);
            assertThat(queue.stillEligible(digest, release.minusSeconds(1))).isFalse();
            assertThat(queue.stillEligible(digest, release)).isTrue();
            db.sql("update watched_market set snoozed_until='2026-12-29 06:10:00Z' where trader_id='bob'").update();
            assertThat(queue.stillEligible(digest, release)).isFalse();
            db.sql("update watched_market set snoozed_until=null where trader_id='bob'").update();
            assertThat(digest.digest()).isTrue();
            assertThat(digest.rows()).hasSize(2);
            assertThat(digest.content()).contains("60 → 55", "— → 60", "23:30 WAT");
            queue.accepted(digest);
            var push = queue.claim(release, true, true);
            assertThat(push.email()).isFalse();
            assertThat(push.rows()).hasSize(2);
            assertThat(queue.stillEligible(push, release)).isTrue();
            queue.accepted(push);
            assertThat(queue.claim(release.plusSeconds(120),true,true)).isNull();
            var history = api.inbox(() -> "bob").entries();
            assertThat(history).allMatch(n -> !n.pending() && n.emailBatch()!=null && n.pushBatch()!=null);
            assertThat(history.getFirst().emailBatch()).isEqualTo(history.getLast().emailBatch());
            assertThat(history.getFirst().pushBatch()).isEqualTo(history.getLast().pushBatch());
            db.sql("""
                    insert into market_notification(trader_id,market_id,kinds,message,email_left,push_left)
                    select 'bob','fictional-final','Trades','Test',0,0 from generate_series(1,30)
                    """).update();
            assertThat(risk.history(() -> "alice")).isEmpty();
            engine.execute(TradeCommand.order(market,"bob","bid",TradeCommand.Outcome.YES,TradeCommand.Side.BUY,55,1));
            sampler.sample();
            assertThat(db.sql("select count(*) from market_notification").query(Integer.class).single()).isEqualTo(30);
            assertThat(api.inbox(() -> "bob").entries().getFirst().message()).isEqualTo("1 share traded");

            db.sql("delete from market_notification").update();
            var report = risk.report(() -> "bob");
            assertThat(report.history().getLast().directional()).isEqualTo("1");
            assertThat(report.positions()).singleElement().satisfies(p -> assertThat(p.outcome()).isEqualTo("YES"));
            assertThat(risk.history(() -> "alice").getLast().directional()).isEqualTo("1");
            assertThat(report.history().getLast().markets()).singleElement().satisfies(m -> {
                assertThat(m.marketId()).isEqualTo(market);
                assertThat(m.net()).isEqualTo("1");
            });
            assertThat(risk.history(() -> "alice").getLast().markets().getFirst().net()).isEqualTo("-1");
            var lagos = java.time.ZoneId.of("Africa/Lagos");
            var day = report.history().getLast().day();
            var later = new PortfolioRiskApi(db, java.time.Clock.fixed(day.plusDays(35).atStartOfDay(lagos).toInstant(), lagos),
                    context.getBean(ExchangeReadModel.class), context.getBean(ExposureMonitor.class), context.getBean(RiskVersions.class));
            var days = later.history(() -> "bob");
            assertThat(days).hasSize(30).allMatch(d -> d.directional().equals("1")
                    && d.markets().equals(report.history().getLast().markets()));
            assertThat(days.getFirst().day()).isEqualTo(day.plusDays(6));
            assertThat(days.getLast().day()).isEqualTo(day.plusDays(35));
            var participants = context.getBean(ParticipantApi.class);
            var target = new ParticipantApi.Target("YES", "Rise", java.math.BigDecimal.valueOf(60));
            var rule = new ParticipantApi.Rule("", 0, "NO", "Fall", 0, false, target);
            participants.configure(() -> "bob", market, rule);
            db.sql("update watched_market set previous_yes=58 where trader_id='bob'").update();
            sampler.sample();
            assertThat(api.inbox(() -> "bob").entries()).isEmpty();
            db.sql("update watched_market set previous_yes=58 where trader_id='bob'").update();
            participants.configure(() -> "bob", market, rule);
            sampler.sample();
            sampler.sample();
            assertThat(api.inbox(() -> "bob").entries()).singleElement().satisfies(n -> {
                assertThat(n.kinds()).isEqualTo("Targets");
                assertThat(n.priority()).isEqualTo(2);
                assertThat(n.message()).isEqualTo("YES ask 58 → 60 (target ≥ 60 credits)");
            });
            participants.configure(() -> "bob", market,
                    new ParticipantApi.Rule("", 1, "Both", "Either", 0, false, target));
            db.sql("update watched_market set previous_yes=59 where trader_id='bob'").update();
            sampler.sample();
            var combined = api.inbox(() -> "bob").entries();
            assertThat(combined).hasSize(2);
            assertThat(combined.getFirst().kinds()).isEqualTo("Prices,Targets");
            assertThat(combined.getFirst().message()).isEqualTo("YES ask 59 → 60 (target ≥ 60 credits)");

            db.sql("""
                    insert into watch_observation(trader_id,market_id,observed_at,yes_ask,volume,series_start)
                    select 'bob','fictional-final',now(),19,0,false from generate_series(1,120)
                    """).update();
            db.sql("update watched_market set muted=true,sampled_at=now()-interval '20 seconds' where trader_id='bob'").update();
            sampler.sample();
            var retained = api.history(() -> "bob", market);
            assertThat(retained).hasSize(120);
            assertThat(retained.getFirst().yes()).isEqualTo(19);
            assertThat(retained.getLast().yes()).isEqualTo(60);
            assertThat(retained.getLast().seriesStart()).isTrue();
            db.sql("update watched_market set recorded_at=now()-interval '16 minutes' where trader_id='bob'").update();
            sampler.sample();
            assertThat(api.history(() -> "bob", market).getLast().seriesStart()).isFalse();
            assertThat(api.inbox(() -> "bob").entries()).hasSize(2);
        } finally {
            IsolatedSchemas.close(context, schema);
        }
    }

    @Test
    void targetsRequireACrossingFromTheOppositeSide() {
        assertThat(NotificationSampler.crosses(61, 59, 60, false)).isTrue();
        assertThat(NotificationSampler.crosses(61, 60, 60, false)).isTrue();
        assertThat(NotificationSampler.crosses(60, 59, 60, false)).isFalse();
        assertThat(NotificationSampler.crosses(59, 61, 60, true)).isTrue();
        assertThat(NotificationSampler.crosses(60, 61, 60, true)).isFalse();
        assertThat(NotificationSampler.crosses(null, 60, 60, true)).isFalse();
        assertThat(NotificationSampler.crosses(61, null, 60, false)).isFalse();
        assertThat(NotificationSampler.priority(List.of("Targets","Closing"), 1, 1)).isEqualTo(3);
    }

    @Test
    void priorityReflectsOnlyQualifyingChanges() {
        assertThat(NotificationSampler.priority(List.of("Closing","Prices"), 10, 2)).isEqualTo(3);
        assertThat(NotificationSampler.priority(List.of("Prices"), 5, 1)).isEqualTo(2);
        assertThat(NotificationSampler.priority(List.of("Prices"), 5, 3)).isZero();
        assertThat(NotificationSampler.priority(List.of("Prices"), 6, 3)).isEqualTo(2);
        assertThat(NotificationSampler.priority(List.of("Prices","Trades"), 1, 1)).isEqualTo(1);
        assertThat(NotificationSampler.priority(List.of("Trades"), 0, 1)).isZero();
    }

    @Test
    void smartWindowsAndOvernightDigestsUseLagosTime() {
        var plan = new NotificationSchedule(true, "22:00", "07:00", "06:00");
        var created = Instant.parse("2026-12-28T20:51:12Z");
        assertThat(plan.due(created, created, false, false)).isEqualTo(Instant.parse("2026-12-28T20:55:00Z"));
        assertThat(plan.due(created, created, false, true)).isEqualTo(created);
        var start = Instant.parse("2026-12-28T21:00:00Z");
        var end = Instant.parse("2026-12-29T06:00:00Z");
        assertThat(plan.quiet(start)).isTrue();
        assertThat(plan.quiet(end)).isFalse();
        assertThat(plan.due(start, start, false, true)).isEqualTo(end);
        assertThat(plan.due(created, start, false, true)).isEqualTo(end);
        assertThat(plan.due(start, start, true, false)).isEqualTo(end);
        assertThat(plan.due(end, end, true, false)).isEqualTo(end.plusSeconds(86400));
        var late = new NotificationSchedule(false, "22:00", "07:00", "23:00");
        assertThat(late.due(end.minusSeconds(1), end.minusSeconds(1), true, false)).isEqualTo(end);
        var lunch = new NotificationSchedule(false, "12:00", "13:30", "");
        assertThat(lunch.quiet(Instant.parse("2026-12-28T11:00:00Z"))).isTrue();
        assertThat(new NotificationSchedule(true, "10:00", "10:00", "").valid()).isFalse();
        assertThat(new NotificationSchedule(true, "", "", "24:01").valid()).isFalse();
    }

    @Test
    void pushUsesPersistentKeyAndEmptyBody() throws Exception {
        var file = directory.resolve("notification.key");
        var push = new WebPush(file);
        assertThat(new WebPush(file).publicKey).isEqualTo(push.publicKey);
        var request = push.request("https://fcm.googleapis.com/fcm/send/synthetic");
        assertThat(request.bodyPublisher().orElseThrow().contentLength()).isZero();
        assertThat(request.headers().firstValue("Authorization").orElseThrow()).startsWith("vapid t=").endsWith("k=" + push.publicKey);
        for (var invalid : List.of("http://localhost/path", "https://fcm.googleapis.com.evil.test/fcm/send/x",
                "https://fcm.googleapis.com/fcm/send/a?b", "https://user@web.push.apple.com/a"))
            assertThat(WebPush.allowed(invalid)).isFalse();
    }

    @Test
    void emailGoesToSyntheticMailboxOnLoopback() throws Exception {
        try (var server = new ServerSocket(0, 1, InetAddress.getByName("127.0.0.1"))) {
            var received = new CompletableFuture<String>();
            Thread.startVirtualThread(() -> {
                try (var socket = server.accept()) {
                    socket.setSoTimeout(5000);
                    var input = new BufferedReader(new InputStreamReader(socket.getInputStream()));
                    var output = new PrintWriter(socket.getOutputStream(),true);
                    output.println("220 local");
                    var text = new StringBuilder();
                    boolean data = false;
                    for (String line; (line = input.readLine()) != null;) {
                        text.append(line).append('\n');
                        if (line.equals("QUIT")) { output.println("221 bye"); break; }
                        if (data && !line.equals(".")) continue;
                        data = line.equals("DATA");
                        output.println(data ? "354 send" : "250 OK");
                    }
                    received.complete(text.toString());
                } catch (Exception failure) { received.completeExceptionally(failure); }
            });
            var time = OffsetDateTime.now();
            var row = new NotificationQueue.Pending(1,"alice","Cup?","Market closed","Closing",time,time,time,true,
                    null,false,"","","08:00",3);
            NotificationDelivery.mail(server.getLocalPort(), new NotificationQueue.Batch("alice",true,null,true,List.of(row)));
            assertThat(received.get(5, TimeUnit.SECONDS)).contains("RCPT TO:<alice@forecast.test>", "Cup?", "Market closed", "Your daily watchlist digest");
        }
    }
}
