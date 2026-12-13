package com.projectforecast.web;

import java.time.OffsetDateTime;
import java.util.List;

import com.projectforecast.web.LiquidityHistory.Sample;

/** Describes synthetic observations for one outcome. Never consulted by trading. */
record LiquidityHealth(State state, String reason) {
    enum State { HEALTHY, LIMITED, LOW, ONE_SIDED, EMPTY, CLOSED, INSUFFICIENT }
    private enum Book { TIGHT, MODERATE, THIN, BIDS, ASKS, EMPTY, CLOSED }

    private static Book book(Sample s) {
        if (s.closed()) return Book.CLOSED;
        if (s.bid() == null) return s.ask() == null ? Book.EMPTY : Book.ASKS;
        if (s.ask() == null) return Book.BIDS;
        long depth = Math.min(s.askShares(), s.bidShares());
        int spread = s.ask() - s.bid();
        if (spread >= 10 || depth < 2) return Book.THIN;
        if (spread <= 4 && depth >= 5) return Book.TIGHT;
        return Book.MODERATE;
    }

    static LiquidityHealth assess(List<Sample> rows, OffsetDateTime now, boolean closed) {
        if (closed) return new LiquidityHealth(State.CLOSED, "This market has closed.");
        if (rows.isEmpty()) return new LiquidityHealth(State.INSUFFICIENT, "No recent observations.");
        var latest = rows.getLast();
        if (latest.observedAt().isBefore(now.minusSeconds(LiquidityHistory.SECONDS))) {
            return new LiquidityHealth(State.INSUFFICIENT, "The last observation is over five minutes old.");
        }
        var condition = book(latest);
        if (condition == Book.CLOSED) return new LiquidityHealth(State.CLOSED, "Closed at the last observation.");
        if (condition == Book.EMPTY) return new LiquidityHealth(State.EMPTY, "No bids or asks at the last observation.");
        if (condition == Book.MODERATE) return new LiquidityHealth(State.LIMITED,
                "The latest spread exceeds 4 credits or a side has fewer than 5 shares.");
        long end = bucket(latest);
        for (int offset = 1; offset < 3; offset++) {
            int i = rows.size() - offset - 1;
            if (i < 0 || bucket(rows.get(i)) != end - offset || book(rows.get(i)) != condition) {
                return new LiquidityHealth(State.INSUFFICIENT, "Waiting for three consecutive samples in the same category.");
            }
        }
        return switch (condition) {
            case TIGHT -> new LiquidityHealth(State.HEALTHY,
                    "Three samples with at least 5 shares per side and a spread of 4 credits or less.");
            case THIN -> new LiquidityHealth(State.LOW,
                    "Three samples with a spread of at least 10 credits or fewer than 2 shares on a side.");
            case BIDS -> new LiquidityHealth(State.ONE_SIDED, "Bids only in the last three samples.");
            case ASKS -> new LiquidityHealth(State.ONE_SIDED, "Asks only in the last three samples.");
            default -> throw new IllegalStateException("Unexpected persistent book category");
        };
    }

    private static long bucket(Sample s) {
        return Math.floorDiv(s.observedAt().toEpochSecond(), LiquidityHistory.SECONDS);
    }
}
