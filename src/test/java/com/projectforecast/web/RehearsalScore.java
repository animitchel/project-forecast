package com.projectforecast.web;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;

import static java.nio.charset.StandardCharsets.UTF_8;
import static java.nio.file.StandardOpenOption.CREATE_NEW;

/** Offline moderator tool. Only the moderator opens the answer file. */
public final class RehearsalScore {
    record Signal(String market, String outcome, String side, String rule) {
        Signal {
            require(market.matches("book-[0-9]{3}") && Set.of("YES", "NO").contains(outcome));
            require(Set.of("SHORTAGE", "WITHDRAWAL", "SLIPPAGE", "WAITING").contains(rule));
            require(rule.equals("SHORTAGE") ? side.equals("BOOK") : Set.of("BUY", "SELL").contains(side));
        }
        String csv() { return String.join(",", market, outcome, side, rule); }
    }

    record Label(String id, Signal signal, int start, int end, boolean material, boolean adjudicable) {
        boolean matches(Signal actual, int second) {
            return signal.equals(actual) && start <= second && second <= end;
        }
    }

    record Alert(long id, Signal signal, int second, String decision, long ack, long review, String source) {}
    record Observation(Signal signal, int second) {}

    static void require(boolean ok) {
        if (!ok) throw new IllegalArgumentException("Invalid rehearsal input, session state or digest");
    }

    static String digest(String data) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(data.getBytes(UTF_8)));
        } catch (java.security.NoSuchAlgorithmException impossible) {
            throw new IllegalStateException(impossible);
        }
    }

    static String seal(Path dir, String plan, String key, String revision) throws IOException {
        require(revision.matches("[a-f0-9]{40}"));
        RehearsalBook.parse(plan);
        labels(plan, key);
        String manifest = UUID.randomUUID() + "," + revision + "," + digest(plan) + "," + digest(key);
        Files.createDirectory(dir, java.nio.file.attribute.PosixFilePermissions.asFileAttribute(
                java.nio.file.attribute.PosixFilePermissions.fromString("rwx------")));
        Files.writeString(dir.resolve("plan.csv"), plan, CREATE_NEW);
        Files.writeString(dir.resolve("manifest"), manifest, CREATE_NEW);
        return digest(manifest);
    }

    static String verify(Path dir, String seal) throws IOException {
        String manifest = Files.readString(dir.resolve("manifest"));
        String plan = Files.readString(dir.resolve("plan.csv"));
        require(digest(manifest).equals(seal) && digest(plan).equals(manifest.split(",")[2]));
        return plan;
    }

    private static Signal signal(String[] fields, int i) {
        return new Signal(fields[i], fields[i + 1], fields[i + 2], fields[i + 3]);
    }

    private static List<Label> labels(String plan, String key) {
        var books = new HashSet<String>();
        for (String line : plan.lines().toList()) {
            var row = line.split(",", -1);
            require(row.length == 6 && books.add(row[0] + "," + row[1]));
        }
        var covered = new HashSet<String>();
        var ids = new HashSet<String>();
        var lines = key.lines().toList();
        require(!books.isEmpty() && !lines.isEmpty() && lines.getFirst().matches("[a-f0-9]{64}"));
        var result = new ArrayList<Label>();
        for (String line : lines.subList(1, lines.size())) {
            var row = line.split(",", -1);
            require(row.length == 9 && row[0].matches("[A-Za-z0-9_-]{1,40}") && ids.add(row[0]));
            require(Set.of("MATERIAL", "BENIGN").contains(row[7]) && Set.of("Y", "N").contains(row[8]));
            var label = new Label(row[0], signal(row, 1), Integer.parseInt(row[5]), Integer.parseInt(row[6]),
                    row[7].equals("MATERIAL"), row[8].equals("Y"));
            require(label.start >= 0 && label.end >= label.start && label.end <= 1200);
            require(result.stream().noneMatch(l -> l.signal.equals(label.signal)
                    && l.start <= label.end && label.start <= l.end));
            covered.add(row[1] + "," + row[2]);
            result.add(label);
        }
        require(covered.equals(books));
        return result;
    }

    static String score(Path dir, String key, String seal, String frozen) throws IOException {
        return readScore(dir, key, seal, frozen).report();
    }

    record ScoredSession(String header, List<Label> labels, List<Alert> alerts, List<Observation> notes) {
        String report() {
            return header + "\n" + evaluate(labels, alerts, notes);
        }
    }

    static ScoredSession readScore(Path dir, String key, String seal, String frozen) throws IOException {
        var plan = verify(dir, seal);
        require(!Files.exists(dir.resolve("failed")));
        String snapshot = Files.readString(dir.resolve("frozen.csv"));
        require(digest(snapshot).equals(frozen) && snapshot.startsWith("FROZEN," + seal + ","));
        require(digest(key).equals(Files.readString(dir.resolve("manifest")).split(",")[3]));
        var alerts = new ArrayList<Alert>();
        var notes = new ArrayList<Observation>();
        for (String line : snapshot.lines().skip(1).toList()) {
            String[] f = line.split(",", -1);
            if (f[0].equals("A")) {
                require(f.length == 11);
                alerts.add(new Alert(Long.parseLong(f[1]), signal(f, 2), Integer.parseInt(f[6]), f[7],
                        Long.parseLong(f[8]), Long.parseLong(f[9]), f[10]));
            } else {
                require(f[0].equals("N") && f.length == 10);
                notes.add(new Observation(signal(f, 1), Integer.parseInt(f[5])));
            }
        }
        return new ScoredSession(snapshot.lines().findFirst().orElseThrow(), labels(plan, key), alerts, notes);
    }

    private static String rate(int n, int d) {
        return d == 0 ? "n/a" : String.format(Locale.ROOT, "%.1f%%", 100.0 * n / d);
    }

    private static String median(List<Long> times) {
        return times.isEmpty() ? "n/a" : times.stream().sorted().toList().get((times.size() - 1) / 2) + "s";
    }

    static String evaluate(List<Label> labels, List<Alert> alerts, List<Observation> notes) {
        int hits = 0, misses = 0, falseAlarms = 0, quiet = 0, extra = 0, discovered = 0;
        int correct = 0, judged = 0, dismissed = 0, uncertain = 0;
        var delays = new ArrayList<Long>();
        var used = new HashSet<Long>();
        var details = new StringBuilder();
        for (var label : labels) {
            var matches = alerts.stream().filter(a -> label.matches(a.signal, a.second))
                    .sorted(Comparator.comparingInt(Alert::second).thenComparingLong(Alert::id)).toList();
            int observations = (int) notes.stream().filter(n -> label.matches(n.signal, n.second)).count();
            String result;
            if (matches.isEmpty()) {
                if (label.material) {
                    misses++;
                    if (observations > 0) discovered++;
                    result = "MISS";
                } else {
                    quiet++;
                    result = "QUIET";
                }
            } else {
                var first = matches.getFirst();
                matches.forEach(a -> require(used.add(a.id)));
                extra += matches.size() - 1;
                if (label.material) { hits++; result = "HIT"; }
                else { falseAlarms++; result = "FALSE_ALARM"; }
                long delay = first.second - label.start;
                delays.add(delay);
                if (first.decision.equals("INSUFFICIENT")) uncertain++;
                if (label.adjudicable && first.review >= 0) {
                    judged++;
                    boolean accepted = first.decision.equals("CONFIRMED");
                    boolean rejected = Set.of("FALSE_POSITIVE", "EXPECTED").contains(first.decision);
                    if (label.material ? accepted : rejected) correct++;
                    if (label.material && rejected) dismissed++;
                }
                result += " alert=" + first.id + " delay=" + delay + "s extra=" + (matches.size() - 1)
                        + " decision=" + first.decision + " source=" + first.source;
            }
            details.append(label.id).append(" ").append(label.signal.csv())
                    .append(label.material ? " MATERIAL " : " BENIGN ")
                    .append(label.adjudicable ? "" : "(unadjudicable) ").append(result)
                    .append(" observations=").append(observations).append("\n");
        }
        int unmatched = alerts.size() - used.size();
        for (var a : alerts) if (!used.contains(a.id)) details.append("UNMATCHED ").append(a.id)
                .append(" ").append(a.signal.csv()).append("\n");
        var ack = alerts.stream().map(Alert::ack).filter(t -> t >= 0).toList();
        var reviews = alerts.stream().map(Alert::review).filter(t -> t >= 0).toList();
        long evidence = alerts.stream().filter(a -> a.review >= 0 && !Set.of("NONE", "GAP").contains(a.source)).count();
        long outside = notes.stream().filter(n -> labels.stream().noneMatch(l -> l.matches(n.signal, n.second))).count();
        return "Detector: hits=" + hits + " misses=" + misses + " falseAlarms=" + falseAlarms + " quiet=" + quiet
                + " duplicates=" + extra + " unmatched=" + unmatched + " precision=" + rate(hits, hits + falseAlarms)
                + " recall=" + rate(hits, hits + misses) + " medianDelay=" + median(delays)
                + "\nOperator: completed=" + reviews.size() + "/" + alerts.size() + " correct=" + correct + "/" + judged
                + " accuracy=" + rate(correct, judged) + " silentDiscoveries=" + discovered + "/" + misses
                + " incorrectDismissals=" + dismissed + " inconclusive=" + uncertain
                + " medianAck=" + median(ack) + " medianReview=" + median(reviews)
                + " evidenceGaps=" + alerts.stream().filter(a -> a.source.equals("GAP")).count()
                + " evidenceCoverage=" + rate((int) evidence, reviews.size())
                + " observations=" + notes.size() + " outsideWindows=" + outside + "\n" + details;
    }

    public static void main(String[] args) throws IOException {
        require(args.length == 5);
        switch (args[0]) {
            case "seal" -> {
                String plan = Files.readString(Path.of(args[1]));
                RehearsalBook.operatorPlan(plan);
                System.out.println(seal(Path.of(args[3]), plan, Files.readString(Path.of(args[2])), args[4]));
            }
            case "score" -> System.out.print(score(Path.of(args[1]), Files.readString(Path.of(args[2])), args[3], args[4]));
            default -> throw new IllegalArgumentException("Expected seal or score");
        }
    }
}
