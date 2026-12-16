package com.projectforecast.web;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Random;
import java.util.TreeMap;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static com.projectforecast.web.RehearsalBook.Pattern.SWEEP;
import static com.projectforecast.web.RehearsalScore.*;
import static org.assertj.core.api.Assertions.assertThat;

class LiquidityStressTest {
    @TempDir Path temp;

    // Within each block the withdrawal variants have identical pre-cancellation books.
    static String plan(int session) {
        var random = new Random(5900 + session);
        var rows = new ArrayList<String>();
        for (int block = 0; block < 4; block++) {
            String outcome = block % 2 == 0 ? "YES" : "NO";
            int price = random.nextInt(20, 66);
            int size = random.nextInt(5, 21);
            int step = random.nextInt(1, 16);
            for (var pattern : RehearsalBook.ORIGINAL) {
                rows.add(outcome + "," + pattern + "," + price + "," + size + "," + step);
            }
            // Straddle the average-cost boundary at identical size and starting price.
            for (int delta : List.of(3, 4)) {
                rows.add(outcome + "," + SWEEP + "," + price + "," + size + "," + delta);
            }
        }
        Collections.shuffle(rows, random);
        var csv = new StringBuilder();
        int id = 100 + 60 * session;
        for (var row : rows) csv.append("book-").append(id++).append(',').append(row).append('\n');
        return csv.toString();
    }

    private static String detector(List<Label> labels, List<Alert> alerts) {
        return evaluate(labels, alerts, List.of()).lines().findFirst().orElseThrow();
    }

    @Test
    void tenSeededReplays() throws Exception {
        var report = new LiquidityShadowReport();
        var books = new TreeMap<String, RehearsalBook>();
        var labels = new ArrayList<Label>();
        var alerts = new ArrayList<Alert>();
        var trace = new StringBuilder();
        var missedCosts = new TreeMap<Integer, Integer>();
        for (int session = 0; session < 10; session++) {
            int seed = 5900 + session;
            String plan = plan(session);
            var parsed = RehearsalBook.parse(plan);
            assertThat(parsed).hasSize(60);
            for (var book : parsed) assertThat(books.put(book.market(), book)).isNull();
            String key = BlindRehearsalTest.scriptedLabels(plan);
            Path dir = temp.resolve("seed-" + seed);
            String seal = seal(dir, plan, key, "0".repeat(40));
            var observer = new LiquidityShadowEvaluator();
            long start = System.nanoTime();
            String frozen = BlindRehearsalTest.run(dir, seal, false, observer);
            long elapsed = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start);
            var result = readScore(dir, key, seal, frozen);
            report.record(seed, plan, observer, result);
            assertThat(result.notes()).isEmpty();
            assertThat(result.labels()).hasSize(64);
            String summary = detector(result.labels(), result.alerts());
            System.out.println("STRESS seed=" + seed + " ms=" + elapsed + " " + summary);
            assertThat(summary).as("seed %s", seed).contains("duplicates=0 unmatched=0 ");
            labels.addAll(result.labels());
            // Alert IDs restart in each schema. Markets are globally unique.
            for (var a : result.alerts()) {
                alerts.add(new Alert(alerts.size() + 1L, a.signal(), a.second(), a.decision(), a.ack(), a.review(), a.source()));
            }
            trace.append(plan).append(key);
            for (var label : result.labels()) {
                var times = result.alerts().stream().filter(a -> label.matches(a.signal(), a.second()))
                        .map(Alert::second).sorted().toList();
                if (times.isEmpty() && label.material() && label.signal().rule().equals("SLIPPAGE")) {
                    var b = books.get(label.signal().market());
                    missedCosts.merge(b.step(), 1, Integer::sum);
                }
                trace.append(label.id()).append(times).append('\n');
            }
        }
        report.finish("baseline", "393b8a09437a279e742f1e3899312bbf9747a5c5fea0ae61a3bceee2b572fa99");
        assertThat(books).hasSize(600);
        String total = detector(labels, alerts);
        System.out.println("STRESS pooled " + total + " sha256=" + digest(trace.toString()));
        System.out.println("STRESS missed slippage by price step " + missedCosts);
        var groups = new TreeMap<String, List<Label>>();
        for (var label : labels) {
            var book = books.get(label.signal().market());
            String group = book.pattern() + "/" + label.signal().rule();
            groups.computeIfAbsent(group, ignored -> new ArrayList<>()).add(label);
        }
        groups.forEach((group, cases) -> {
            var relevant = alerts.stream().filter(a -> cases.stream()
                    .anyMatch(l -> l.matches(a.signal(), a.second()))).toList();
            System.out.println("STRESS " + group + " " + detector(cases, relevant));
        });
        assertThat(total).contains("hits=405 misses=134 falseAlarms=19 quiet=82 duplicates=0 unmatched=0 ");
        // Pin the plan, scripted labels and per-window detection seconds, excluding wall time and session IDs.
        assertThat(digest(trace.toString())).isEqualTo("94adf95d1163675596e261ba39bab89d1313fbe8fdeac3adb523672b527a6d3f");
    }
}
