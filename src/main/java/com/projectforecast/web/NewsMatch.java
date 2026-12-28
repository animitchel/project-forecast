package com.projectforecast.web;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

record NewsMatch(String event, String reason) {
    // The withdrawn Falcons question is deliberately absent.
    private static final Map<String, List<String>> RULES = Map.of(
            "mpc-309", List.of("monetary policy committee", "monetary policy rate", "mpc", "interest rate", "interest rates"),
            "ngx-26", List.of("ngx", "all share index", "nigerian exchange"),
            "president-27", List.of("presidential election", "presidential elections", "presidential poll", "presidential vote"),
            "governors-27", List.of("governorship", "gubernatorial", "governor elections"),
            "afcon-27", List.of("afcon", "africa cup of nations"),
            "asake-27", List.of("asake"),
            "ayra-27", List.of("ayra starr", "aye kan"));

    private static String normalize(String text) {
        return " " + text.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]+", " ").strip() + " ";
    }

    static NewsMatch suggest(String headline, String summary) {
        String title = normalize(headline), body = normalize(summary);
        var top = new LinkedHashMap<String,String>();
        int best = 0;
        for (var rule : RULES.entrySet()) {
            int score = 0;
            String reason = "";
            for (String term : rule.getValue()) {
                String needle = " " + term + " ";
                int points = title.contains(needle) ? 2 : body.contains(needle) ? 1 : 0;
                if (points > 0) {
                    score += points;
                    reason += (reason.isEmpty() ? "" : ", ") + term;
                }
            }
            if (score > best) {
                top.clear();
                best = score;
            }
            if (score > 0 && score == best) top.put(rule.getKey(), reason);
        }
        if (top.size() != 1) return new NewsMatch(null, top.isEmpty() ? "No keywords" : "Tied keywords");
        var winner = top.firstEntry();
        return new NewsMatch(winner.getKey(), "Keywords · " + winner.getValue());
    }
}
