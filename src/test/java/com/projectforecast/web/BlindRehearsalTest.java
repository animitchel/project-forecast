package com.projectforecast.web;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.*;
import java.time.temporal.ChronoUnit;
import java.util.Base64;
import java.util.List;
import java.util.UUID;

import com.projectforecast.ForecastApplication;
import com.projectforecast.IsolatedSchemas;
import com.projectforecast.TradingEngine;
import com.projectforecast.TradingScenario;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.support.GenericApplicationContext;
import org.springframework.jdbc.core.simple.JdbcClient;

import static com.projectforecast.web.RehearsalScore.*;
import static java.nio.file.StandardOpenOption.CREATE_NEW;
import static org.assertj.core.api.Assertions.*;

class BlindRehearsalTest {
    @TempDir Path temp;

    private static final class ReplayClock extends Clock {
        volatile Instant now;
        @Override public Instant instant() { return now == null ? Instant.now() : now; }
        @Override public ZoneId getZone() { return ZoneOffset.UTC; }
        @Override public Clock withZone(ZoneId zone) { return Clock.fixed(instant(), zone); }
    }

    private static ConfigurableApplicationContext start(String schema, ReplayClock clock, Path accounts, int port) {
        return new SpringApplicationBuilder(ForecastApplication.class).profiles("local-web", "blind-run")
                .initializers(app -> ((GenericApplicationContext) app).registerBean("replayClock", Clock.class,
                        () -> clock, definition -> definition.setPrimary(true)))
                .run("--spring.flyway.schemas=" + schema, "--spring.datasource.hikari.schema=" + schema,
                        "--forecast.accounts-file=" + accounts, "--server.address=127.0.0.1", "--server.port=" + port,
                        "--forecast.pilot-rehearsal=false", "--forecast.liquidity-sampling=false",
                        "--forecast.cutoff-delay=PT1H", "--forecast.settlement-delay=PT1H",
                        "--spring.main.banner-mode=off", "--logging.level.root=ERROR");
    }

    private static void seed(JdbcClient db, List<RehearsalBook> books, Instant start) {
        for (var b : books) {
            var cutoff = b.pattern() == RehearsalBook.Pattern.CLOSE ? start.plusSeconds(1100) : start.plusSeconds(86400);
            db.sql("""
                    insert into market(id, category, question, closes_at, publication_state)
                    values (?, 'SPORTS', ?, ?, 'OPEN')
                    """).params(b.market(), "Fictional market " + b.market(), cutoff.atOffset(ZoneOffset.UTC)).update();
            db.sql("insert into credit_account(id) values (?)").param("collateral/" + b.market()).update();
            for (var actor : List.of(b.maker(), b.buyer())) {
                db.sql("insert into trader(id, eligible) values (?, true)").param(actor).update();
                db.sql("insert into credit_account(id, balance) values (?, 10000), (?, 0)")
                        .params("available/" + actor, "reserved/" + actor).update();
                db.sql("update credit_account set balance = balance - 10000 where id = 'issuance'").update();
                db.sql("""
                        insert into credit_journal(debit_account, credit_account, amount, reason)
                        values ('issuance', ?, 10000, 'FIXTURE_GRANT')
                        """).param("available/" + actor).update();
            }
        }
    }

    private static String snapshot(JdbcClient owner, Instant start, Instant ready, List<BlindSession.Note> notes) {
        var rows = owner.sql("""
                select id, market_id, outcome, side, kind, opened_at, acknowledged_at, resolved_at,
                       classification, (select source from liquidity_review where alert_id = i.id
                       and source is not null order by revision desc limit 1) as source
                from liquidity_investigation i order by id
                """).query((r, n) -> {
            Instant opened = r.getTimestamp("opened_at").toInstant();
            var ack = r.getTimestamp("acknowledged_at");
            var done = r.getTimestamp("resolved_at");
            var signal = new Signal(r.getString("market_id"), r.getString("outcome"),
                    r.getString("side"), r.getString("kind"));
            return "A," + r.getLong("id") + "," + signal.csv() + "," + Duration.between(start, opened).toSeconds()
                    + "," + (done == null ? "PENDING" : r.getString("classification"))
                    + "," + (ack == null ? -1 : Duration.between(ready, ack.toInstant()).toSeconds())
                    + "," + (done == null ? -1 : Duration.between(ack.toInstant(), done.toInstant()).toSeconds())
                    + "," + (done == null ? "NONE" : r.getString("source")) + "\n";
        }).list();
        var result = new StringBuilder(String.join("", rows));
        for (var n : notes) {
            result.append("N,").append(new Signal(n.market(), n.outcome(), n.side(), n.rule()).csv()).append(',')
                    .append(n.second()).append(',').append(n.confidence()).append(',').append(n.key()).append(',')
                    .append(digest(n.evidence())).append(',')
                    .append(Base64.getEncoder().encodeToString(n.evidence().getBytes(java.nio.charset.StandardCharsets.UTF_8)))
                    .append('\n');
        }
        return result.toString();
    }

    static String run(Path dir, String seal, boolean interactive) throws Exception {
        return run(dir, seal, interactive, (db, start, tick) -> {});
    }

    interface Observer {
        void capture(JdbcClient db, Instant start, int tick);
    }

    static String run(Path dir, String seal, boolean interactive, Observer observer) throws Exception {
        String plan = verify(dir, seal);
        var books = interactive ? RehearsalBook.operatorPlan(plan) : RehearsalBook.parse(plan);
        var schema = "pilot_test_" + UUID.randomUUID().toString().replace("-", "");
        var accounts = dir.resolve("accounts.properties");
        var clock = new ReplayClock();
        var started = Instant.now();
        var origin = started.truncatedTo(ChronoUnit.SECONDS).minusSeconds(1200);
        Files.writeString(dir.resolve("started"), started + "," + origin + "," + books.size(), CREATE_NEW);
        try {
            clock.now = origin;
            var app = start(schema, clock, accounts, 0);
            var owner = IsolatedSchemas.owner(app, schema);
            try {
                seed(app.getBean(JdbcClient.class), books, origin);
                for (int tick = 0; tick <= 1200; tick += 300) {
                    var engine = app.getBean(TradingEngine.class);
                    for (var book : books) book.run(tick, engine, offset -> clock.now = origin.plusSeconds(offset));
                    clock.now = origin.plusSeconds(tick);
                    app.getBean(LiquidityHistory.class).capture();
                    // Fault injection only in this disposable schema. Omit one or two observations.
                    if (tick == 900) for (var b : books) {
                        int from = switch (b.pattern()) {
                            case GAP -> 600;
                            case ONE_GAP -> 900;
                            default -> 0;
                        };
                        if (from != 0) owner.sql("delete from liquidity_sample where market_id = ? and observed_at >= ?")
                                .params(b.market(), origin.plusSeconds(from).atOffset(ZoneOffset.UTC)).update();
                    }
                    observer.capture(app.getBean(JdbcClient.class), origin, tick);
                    app.getBean(LiquidityAlerts.class).scan();
                    if (tick == 900) {
                        String before = snapshot(owner, origin, origin, List.of());
                        app.close();
                        app = start(schema, clock, accounts, interactive ? 8080 : 0);
                        app.getBean(LiquidityAlerts.class).scan();
                        assertThat(snapshot(owner, origin, origin, List.of())).isEqualTo(before);
                    }
                }
                var rules = app.getBean(LiquidityAlerts.class).board().rules();
                require(rules.equals(new LiquidityAlerts.Rules(5, 3, 5)));
                TradingScenario.assertInvariants(app.getBean(JdbcClient.class));
                var session = app.getBean(BlindSession.class);
                clock.now = null;
                session.open(origin, books);
                var ready = Instant.now();
                Files.writeString(dir.resolve("ready"), ready.toString(), CREATE_NEW);
                if (interactive) {
                    System.out.println("Blind replay ready on loopback. Waiting for moderator freeze.");
                    while (!Files.exists(dir.resolve("freeze"))) {
                        require(Instant.now().isBefore(ready.plusSeconds(3600)));
                        Thread.sleep(500);
                    }
                } else {
                    var board = session.read(null);
                    assertThat(board.books()).hasSize(books.size());
                    assertThat(board.observations()).isEmpty();
                    assertThat(board.window().truncated()).isFalse();
                    assertThat(owner.sql("select count(*) from liquidity_alert where reason = 'CLOSED'").query(Long.class).single())
                            .isEqualTo(books.stream().filter(b -> b.pattern() == RehearsalBook.Pattern.CLOSE).count());
                }
                var notes = session.freeze();
                app.close();
                TradingScenario.assertInvariants(owner);
                String data = "FROZEN," + seal + "," + origin + "," + started + "," + ready + "," + Instant.now()
                        + "," + books.size() + ",5,3,5,300," + (interactive ? "MANUAL" : "AUTO") + "\n"
                        + snapshot(owner, origin, ready, notes);
                verify(dir, seal);
                Files.writeString(dir.resolve("frozen.csv"), data, CREATE_NEW);
                return digest(data);
            } finally {
                app.close();
                owner.sql("drop schema " + schema + " cascade").update();
            }
        } catch (Throwable failure) {
            Files.writeString(dir.resolve("failed"), Instant.now() + " " + failure.getClass().getSimpleName(), CREATE_NEW);
            throw failure;
        }
    }

    @Test
    void rehearsal() throws Exception {
        String external = System.getenv("FORECAST_BLIND_DIR");
        if (external != null) {
            var dir = Path.of(external).toRealPath();
            require(!dir.startsWith(Path.of("").toRealPath()));
            String seal = System.getenv("FORECAST_BLIND_SEAL");
            require(seal != null && !Files.exists(dir.resolve("freeze")));
            verify(dir, seal);
            var git = new ProcessBuilder("git", "rev-parse", "HEAD").start();
            String revision = git.inputReader().readLine();
            require(git.waitFor() == 0 && Files.readString(dir.resolve("manifest")).split(",")[1].equals(revision));
            System.out.println("Frozen SHA-256 " + run(dir, seal, true));
            return;
        }
        String plan = RehearsalBook.generate(58);
        String key = scriptedLabels(plan);
        Path dir = temp.resolve("session");
        String seal = seal(dir, plan, key, "0".repeat(40));
        String frozen = run(dir, seal, false);
        String report = score(dir, key, seal, frozen);
        System.out.println("BLIND " + report);
        assertThat(report).contains("hits=28 misses=8 falseAlarms=1 quiet=7 duplicates=0 unmatched=0",
                "completed=0/29", "accuracy=n/a");
        assertThatThrownBy(() -> run(dir, seal, false)).isInstanceOf(java.nio.file.FileAlreadyExistsException.class);
        assertThatThrownBy(() -> score(dir, key + "x", seal, frozen)).isInstanceOf(IllegalArgumentException.class);
        Files.writeString(dir.resolve("frozen.csv"), "x", java.nio.file.StandardOpenOption.APPEND);
        assertThatThrownBy(() -> score(dir, key, seal, frozen)).isInstanceOf(IllegalArgumentException.class);
    }

    static String scriptedLabels(String plan) {
        var key = new StringBuilder("a".repeat(64) + "\n");
        for (var b : RehearsalBook.parse(plan)) {
            String prefix = b.market() + "," + b.outcome() + ",";
            String row = switch (b.pattern()) {
                case EMPTY, MIXED -> "BOOK,SHORTAGE,1190,1200,MATERIAL,Y";
                case TIGHT -> "BOOK,SHORTAGE,1110,1200,BENIGN,Y";
                case WAIT -> "BUY,WAITING,1110,1200," + (b.price() < 43 ? "BENIGN" : "MATERIAL") + ",N";
                case ACTIVE -> "BUY,WAITING,1110,1200,MATERIAL,N";
                case PARKED, WIDE -> "BUY,WAITING,1110,1200,BENIGN,N";
                case BEFORE -> "SELL,WITHDRAWAL,810,900,BENIGN,Y";
                case RECOVER, CLOSE, GAP, AFTER, ONE_GAP -> "SELL,WITHDRAWAL,810,900,MATERIAL,Y";
                case REPLACE, MULTI_SAME -> "SELL,WITHDRAWAL,1110,1200,BENIGN,Y";
                case PARTIAL -> "SELL,WITHDRAWAL,1110,1200," + (b.size() - b.size() / 2 >= 5 ? "MATERIAL" : "BENIGN") + ",Y";
                case PULL, SPLIT, WORSE, BOTH, MULTI_WORSE -> "SELL,WITHDRAWAL,1110,1200,MATERIAL,Y";
                case SWEEP, LADDER -> null;
            };
            if (row != null) key.append(b.market()).append(',').append(prefix).append(row).append('\n');
            // A replacement at 899 is itself eligible to wait at 1199. Use the existing wait proxy.
            if (b.pattern() == RehearsalBook.Pattern.BEFORE) {
                key.append(b.market()).append("-wait,").append(prefix).append("BUY,WAITING,1199,1200,")
                        .append(b.price() < 43 ? "BENIGN" : "MATERIAL").append(",N\n");
            }
            if (row == null || b.pattern() == RehearsalBook.Pattern.BOTH) {
                int levels = b.pattern() == RehearsalBook.Pattern.LADDER ? 2 * b.size() - 3 : b.size() - 1;
                key.append(b.market()).append("-cost,").append(prefix).append("BUY,SLIPPAGE,1110,1200,")
                        .append(levels * b.step() >= 12 ? "MATERIAL" : "BENIGN").append(",Y\n");
            }
        }
        return key.toString();
    }
}
