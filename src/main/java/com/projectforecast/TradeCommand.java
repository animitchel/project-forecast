package com.projectforecast;

import java.util.Objects;

public record TradeCommand(String market, String actor, Operation operation, String key,
                           Outcome outcome, Side side, int price, long quantity, long orderSequence) {
    public static final long MAX_QUANTITY = 1_000_000;

    public enum Operation { MINT, MERGE, ORDER, CANCEL, CLOSE }
    public enum Outcome { YES, NO }
    public enum Side { BUY, SELL }

    public TradeCommand {
        require(market != null && !market.isBlank(), "Market is required");
        require(actor != null && !actor.isBlank(), "Actor is required");
        require(key != null && key.matches("[A-Za-z0-9._-]{1,80}"), "Invalid request key");
        Objects.requireNonNull(operation, "Operation is required");
        switch (operation) {
            case ORDER -> require(outcome != null && side != null && price >= 1 && price <= 99
                    && quantity >= 1 && quantity <= MAX_QUANTITY && orderSequence == 0, "Invalid order");
            case MINT, MERGE -> require(outcome == null && side == null && price == 0
                    && quantity >= 1 && quantity <= MAX_QUANTITY && orderSequence == 0, "Invalid pair quantity");
            case CANCEL, CLOSE -> require(outcome == null && side == null && price == 0 && quantity == 0
                    && (operation == Operation.CANCEL ? orderSequence > 0 : orderSequence == 0),
                    "Invalid lifecycle command");
        }
    }

    public static TradeCommand pairs(String market, String actor, Operation operation, String key, long quantity) {
        require(operation == Operation.MINT || operation == Operation.MERGE, "Expected mint or merge");
        return new TradeCommand(market, actor, operation, key, null, null, 0, quantity, 0);
    }

    public static TradeCommand order(String market, String actor, String key, Outcome outcome, Side side,
                                     int price, long quantity) {
        return new TradeCommand(market, actor, Operation.ORDER, key, outcome, side, price, quantity, 0);
    }

    public static TradeCommand cancel(String market, String actor, String key, long orderSequence) {
        return new TradeCommand(market, actor, Operation.CANCEL, key, null, null, 0, 0, orderSequence);
    }

    public static TradeCommand close(String market, String key) {
        return new TradeCommand(market, "maintenance", Operation.CLOSE, key, null, null, 0, 0, 0);
    }

    static void require(boolean condition, String message) {
        if (!condition) {
            throw new RejectedCommand(message);
        }
    }

    public static final class RejectedCommand extends IllegalArgumentException {
        RejectedCommand(String message) {
            super(message);
        }
    }
}
