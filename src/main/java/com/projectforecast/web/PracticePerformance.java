package com.projectforecast.web;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.TreeSet;

import org.springframework.jdbc.core.simple.JdbcClient;

record PracticePerformance(boolean listed, int current, int best, List<Score> accuracy, List<Score> streaks) {
    record Score(String name, int points, int outOf, int rank) {}
    record Pick(String name, LocalDate day, Boolean correct) {}

    static PracticePerformance read(JdbcClient db, String id) {
        boolean listed = db.sql("select listed from discovery_ranking where trader_id=:id")
                .param("id", id).query(Boolean.class).optional().orElse(false);
        var today = db.sql("select (now() at time zone 'Africa/Lagos')::date").query(LocalDate.class).single();
        var picks = db.sql("""
                select p.trader_id as name, (p.picked_at at time zone 'Africa/Lagos')::date as day,
                       p.answer=r.outcome as correct
                from discovery_pick p join discovery_event e on e.id=p.event_id
                join trader t on t.id=p.trader_id
                join web_account w on w.trader_id=t.id
                left join discovery_ranking l on l.trader_id=t.id
                left join discovery_result r on r.event_id=e.id and r.reviewed_at between e.cutoff and now()
                where t.eligible and w.role='TRADER' and (t.id=:id or l.listed)
                  and e.published_at <= now()
                """).param("id", id).query(Pick.class).list();
        return calculate(id, listed, today, picks);
    }

    static PracticePerformance calculate(String id, boolean listed, LocalDate today, List<Pick> picks) {
        var accuracy = new ArrayList<Score>();
        var streaks = new ArrayList<Score>();
        int current = 0, best = 0;
        var groups = picks.stream().collect(java.util.stream.Collectors.groupingBy(Pick::name));
        for (var group : groups.entrySet()) {
            var name = group.getKey();
            var days = new TreeSet<LocalDate>();
            int scored = 0, correct = 0;
            for (var pick : group.getValue()) {
                days.add(pick.day());
                if (pick.correct() != null) {
                    scored++;
                    if (pick.correct()) correct++;
                }
            }
            int run = 0, longest = 0;
            LocalDate previous = null;
            for (var day : days) {
                run = day.minusDays(1).equals(previous) ? run + 1 : 1;
                longest = Math.max(longest, run);
                previous = day;
            }
            if (days.last().isBefore(today.minusDays(1))) run = 0;
            if (name.equals(id)) {
                current = run;
                best = longest;
                if (!listed) continue;
            }
            if (run > 0) streaks.add(new Score(name, run, 1, 0));
            if (scored >= 3) accuracy.add(new Score(name, correct, scored, 0));
        }
        return new PracticePerformance(listed, current, best, rank(accuracy), rank(streaks));
    }

    // Compare exact fractions before rounding for display.
    private static int compare(Score a, Score b) {
        return Long.compare((long) b.points * a.outOf, (long) a.points * b.outOf);
    }

    private static List<Score> rank(List<Score> scores) {
        scores.sort(((java.util.Comparator<Score>) PracticePerformance::compare).thenComparing(Score::name));
        int rank = 0;
        for (int i = 0; i < scores.size(); i++) {
            var score = scores.get(i);
            if (i == 0 || compare(score, scores.get(i - 1)) != 0) rank = i + 1;
            scores.set(i, new Score(score.name, score.points, score.outOf, rank));
        }
        return scores;
    }
}
