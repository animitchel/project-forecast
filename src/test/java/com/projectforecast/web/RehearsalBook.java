package com.projectforecast.web;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Random;
import java.util.function.IntConsumer;

import com.projectforecast.TradeCommand;
import com.projectforecast.TradingEngine;
import com.projectforecast.TradeCommand.Outcome;
import static com.projectforecast.TradeCommand.Side.*;
import static com.projectforecast.web.RehearsalScore.require;

record RehearsalBook(String market, Outcome outcome, Pattern pattern, int price, int size, int step) {
    enum Pattern { TIGHT, EMPTY, MIXED, PULL, SPLIT, REPLACE, WORSE, SWEEP, WAIT, BOTH, GAP, RECOVER, CLOSE,
        PARTIAL, MULTI_WORSE, MULTI_SAME, LADDER, ONE_GAP, BEFORE, AFTER, PARKED, ACTIVE, WIDE }

    static final List<Pattern> ORIGINAL = List.of(Pattern.TIGHT, Pattern.EMPTY, Pattern.MIXED, Pattern.PULL,
            Pattern.SPLIT, Pattern.REPLACE, Pattern.WORSE, Pattern.SWEEP, Pattern.WAIT, Pattern.BOTH,
            Pattern.GAP, Pattern.RECOVER, Pattern.CLOSE);

    static List<RehearsalBook> operatorPlan(String plan) {
        var books = parse(plan);
        require(books.stream().allMatch(b -> ORIGINAL.contains(b.pattern())));
        return books;
    }

    static List<RehearsalBook> parse(String plan) {
        var rows = plan.lines().map(line -> {
            var f = line.split(",", -1);
            require(f.length == 6 && f[0].matches("book-[0-9]{3}"));
            var book = new RehearsalBook(f[0], Outcome.valueOf(f[1]), Pattern.valueOf(f[2]),
                    Integer.parseInt(f[3]), Integer.parseInt(f[4]), Integer.parseInt(f[5]));
            require(book.price >= 20 && book.price <= 65 && book.size >= 3 && book.size <= 20
                    && book.step >= 1 && book.step <= 15);
            return book;
        }).toList();
        require(!rows.isEmpty() && rows.size() <= 60 && rows.stream().map(RehearsalBook::market).distinct().count() == rows.size());
        return rows;
    }

    public static void main(String[] args) {
        require(args.length == 1);
        System.out.print(generate(Long.parseLong(args[0])));
    }

    static String generate(long seed) {
        var random = new Random(seed);
        var patterns = new ArrayList<>(List.of("TIGHT TIGHT TIGHT TIGHT TIGHT TIGHT EMPTY EMPTY MIXED MIXED MIXED PULL SPLIT PULL REPLACE WORSE WORSE SWEEP SWEEP SWEEP SWEEP SWEEP SWEEP WAIT WAIT WAIT WAIT WAIT BOTH BOTH BOTH BOTH GAP GAP GAP GAP RECOVER RECOVER CLOSE CLOSE".split(" ")));
        Collections.shuffle(patterns, random);
        var plan = new StringBuilder();
        for (int i = 0; i < patterns.size(); i++) {
            plan.append("book-").append(100 + i).append(',').append(random.nextBoolean() ? "YES" : "NO")
                    .append(',').append(patterns.get(i)).append(',').append(30 + random.nextInt(25))
                    .append(',').append(5 + random.nextInt(4)).append(',').append(2 + random.nextInt(6)).append('\n');
        }
        return plan.toString();
    }

    String maker() { return market + "-maker"; }
    String buyer() { return market + "-buyer"; }

    private long bid(TradingEngine engine, String key, int limit, int quantity) {
        return engine.execute(TradeCommand.order(market, buyer(), key, outcome, BUY, limit, quantity));
    }

    private void sweep(TradingEngine engine) {
        engine.execute(TradeCommand.pairs(market, maker(), TradeCommand.Operation.MINT, "mint", size));
        engine.execute(TradeCommand.order(market, maker(), "first", outcome, SELL, price, 1));
        engine.execute(TradeCommand.order(market, maker(), "second", outcome, SELL, price + step, size - 1));
        bid(engine, "take", price + step, size);
    }

    void run(int tick, TradingEngine engine, IntConsumer move) {
        if (tick == 600 && (pattern == Pattern.EMPTY || pattern == Pattern.MIXED)) {
            move.accept(590);
            long id = bid(engine, "first", price, 1);
            if (pattern == Pattern.EMPTY) engine.execute(TradeCommand.cancel(market, buyer(), "gone", id));
        }
        if (tick == 900 && pattern == Pattern.MIXED) {
            move.accept(780);
            engine.execute(TradeCommand.cancel(market, buyer(), "gone", bid(engine, "first", price, 1)));
        }
        if (tick == 900) {
            switch (pattern) {
                case WAIT, PARKED, ACTIVE, WIDE -> {
                    move.accept(810);
                    bid(engine, "wait", price, size);
                }
                case RECOVER, CLOSE, GAP, ONE_GAP, BEFORE, AFTER -> {
                    move.accept(810);
                    engine.execute(TradeCommand.cancel(market, buyer(), "pull", bid(engine, "quote", price, size)));
                    if (pattern == Pattern.BEFORE) {
                        move.accept(899);
                        bid(engine, "restore", price, size);
                    }
                }
                default -> { }
            }
        }
        if (tick != 1200) return;
        if (pattern == Pattern.AFTER) {
            move.accept(901);
            bid(engine, "restore", price, size);
            return;
        }
        move.accept(1110);
        switch (pattern) {
            case MIXED, RECOVER -> bid(engine, "return", price, size);
            case CLOSE -> engine.execute(TradeCommand.close(market, "cutoff"));
            case SWEEP -> sweep(engine);
            case PARTIAL, MULTI_WORSE, MULTI_SAME -> {
                long id = bid(engine, "quote", price, size);
                engine.execute(TradeCommand.cancel(market, buyer(), "remove", id));
                move.accept(1120);
                int first = size / 2;
                bid(engine, "one", pattern == Pattern.MULTI_WORSE ? price - 1 : price, first);
                bid(engine, "two", pattern == Pattern.MULTI_SAME ? price : price - step, size - first);
            }
            case LADDER -> {
                engine.execute(TradeCommand.pairs(market, maker(), TradeCommand.Operation.MINT, "mint", size));
                for (int i = 0; i < 3; i++) {
                    engine.execute(TradeCommand.order(market, maker(), "ask-" + i, outcome, SELL,
                            price + i * step, i == 2 ? size - 2 : 1));
                }
                bid(engine, "take", price + 2 * step, size);
            }
            case ACTIVE, WIDE -> {
                engine.execute(TradeCommand.pairs(market, maker(), TradeCommand.Operation.MINT, "mint", 1));
                int ask = price + (pattern == Pattern.WIDE ? 7 : 2);
                engine.execute(TradeCommand.order(market, maker(), "ask", outcome, SELL, ask, 1));
                if (pattern == Pattern.ACTIVE) bid(engine, "take", ask, 1);
            }
            case TIGHT -> {
                engine.execute(TradeCommand.pairs(market, maker(), TradeCommand.Operation.MINT, "mint", size));
                engine.execute(TradeCommand.order(market, maker(), "ask", outcome, SELL, price + 1, size));
                bid(engine, "bid", price, size);
                bid(engine, "partial", price + 1, 1);
            }
            case SPLIT, PULL, BOTH, REPLACE, WORSE -> {
                int part = pattern == Pattern.SPLIT ? size / 2 : size;
                long first = bid(engine, "bid", price, part);
                long second = part < size ? bid(engine, "next", price, size - part) : 0;
                engine.execute(TradeCommand.cancel(market, buyer(), "remove", first));
                if (second > 0) engine.execute(TradeCommand.cancel(market, buyer(), "remove-next", second));
                if (pattern == Pattern.REPLACE || pattern == Pattern.WORSE) {
                    move.accept(1120);
                    bid(engine, "restore", pattern == Pattern.WORSE ? price - step : price, size);
                }
                if (pattern == Pattern.BOTH) sweep(engine);
            }
            default -> { }
        }
    }
}
