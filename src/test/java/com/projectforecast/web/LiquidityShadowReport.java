package com.projectforecast.web;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.TreeMap;

import static com.projectforecast.web.LiquidityShadowEvaluator.*;
import static com.projectforecast.web.RehearsalScore.*;
import static org.assertj.core.api.Assertions.assertThat;

final class LiquidityShadowReport {
    private final List<Label> labels = new ArrayList<>();
    private final EnumMap<Method, List<Alert>> alerts = new EnumMap<>(Method.class);
    private final TreeMap<String, String> patterns = new TreeMap<>();
    private final EnumMap<Coverage, Integer> coverage = new EnumMap<>(Coverage.class);
    private final StringBuilder trace = new StringBuilder();

    void record(int seed, String plan, LiquidityShadowEvaluator observer, ScoredSession result) {
        var books = RehearsalBook.parse(plan);
        assertThat(books).hasSize(60);
        assertThat(result.labels()).hasSize(seed < 6000 ? 64 : 68);
        for (var b : books) assertThat(patterns.put(b.market(), b.pattern().name())).isNull();
        trace.append(seed).append(plan);
        labels.addAll(result.labels());
        if (seed >= 6000) {
            var waits = result.alerts().stream().filter(a -> patterns.get(a.signal().market()).equals("BEFORE")
                    && a.signal().rule().equals("WAITING")).toList();
            assertThat(waits).hasSize(4).allMatch(a -> a.second() == 1200);
        }
        for (var row : observer.evidence()) {
            coverage.merge(row.coverage(), 1, Integer::sum);
            trace.append(row).append('\n');
        }
        for (var method : Method.values()) {
            var found = observer.compare(method, result.alerts());
            var pooled = alerts.computeIfAbsent(method, k -> new ArrayList<>());
            for (var a : found) {
                pooled.add(new Alert(pooled.size() + 1L, a.signal(), a.second(), a.decision(), a.ack(), a.review(), a.source()));
            }
        }
    }

    void finish(String suite, String expectedDigest) {
        assertThat(patterns).hasSize(600);
        assertThat(labels).hasSize(suite.equals("baseline") ? 640 : 680);
        System.out.println("SHADOW " + suite + " coverage=" + coverage);
        var baseline = alerts.get(Method.SCANNER);
        alerts.forEach((method, findings) -> {
            String summary = evaluate(labels, findings, List.of()).lines().findFirst().orElseThrow();
            assertThat(summary).as("%s %s", suite, method).contains("duplicates=0 unmatched=0 ");
            var changes = new TreeMap<String, Integer>();
            var byPattern = new TreeMap<String, Integer>();
            trace.append(method);
            for (var label : labels) {
                int before = detected(label, baseline);
                int after = detected(label, findings);
                trace.append(label).append('=').append(after).append('\n');
                if (before == after) continue;
                assertThat(before < 0 || after < 0).as("Unexpected delay change %s", label.id()).isTrue();
                String change = label.material() ? (before < 0 ? "gain" : "loss")
                        : (before < 0 ? "newFalse" : "removedFalse");
                changes.merge(change, 1, Integer::sum);
                byPattern.merge(change + "/" + patterns.get(label.signal().market()), 1, Integer::sum);
            }
            System.out.println("SHADOW " + suite + " " + method + " " + summary + " " + changes + " " + byPattern);
        });
        String actual = digest(trace.toString());
        System.out.println("SHADOW " + suite + " digest=" + actual);
        assertThat(actual).as("%s plans, evidence, labels and detection times", suite).isEqualTo(expectedDigest);
    }

    private static int detected(Label label, List<Alert> alerts) {
        return alerts.stream().filter(a -> label.matches(a.signal(), a.second())).mapToInt(Alert::second).min().orElse(-1);
    }
}
