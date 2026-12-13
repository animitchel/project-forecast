package com.projectforecast;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static com.projectforecast.TradeCommand.Operation.MINT;
import static com.projectforecast.TradeCommand.Outcome.YES;
import static com.projectforecast.TradeCommand.Side.BUY;
import static com.projectforecast.TradeCommand.Side.SELL;

/** A phase finishes before the next phase starts. Execution order within a phase is deliberately concurrent. */
record LiquidityWorkload(String name, int traders, int markets, List<List<TradeCommand>> phases,
                         int expectedFills, int expectedFilledOrders, boolean observe) {
    private static String actor(int i) { return "bench-user-" + i; }
    private static String market(int i) { return "bench-market-" + i; }

    static LiquidityWorkload balanced(int traders, int orders, int markets, boolean observe) {
        var batch = new ArrayList<TradeCommand>();
        for (int i = 0; i < orders; i++) {
            batch.add(TradeCommand.order(market(i / 2 % markets), actor(i % traders), "order-" + i,
                    YES, i % 2 == 0 ? SELL : BUY, 50, 1));
        }
        return new LiquidityWorkload("balanced", traders, markets, List.of(batch), orders / 2, orders, observe);
    }

    static List<LiquidityWorkload> standard() {
        var bids = new ArrayList<TradeCommand>();
        var asks = new ArrayList<TradeCommand>();
        var levels = new ArrayList<TradeCommand>();
        for (int i = 0; i < 100; i++) {
            bids.add(TradeCommand.order(market(0), actor(i % 10), "bid-" + i, YES, BUY, 50, 1));
            asks.add(TradeCommand.order(market(0), actor(i % 10), "ask-" + i, YES, SELL, 50, 1));
            if (i < 99) levels.add(TradeCommand.order(market(0), actor(i % 9), "level-" + i, YES, SELL, 50 + i % 3, 1));
        }
        var buyers = new ArrayList<TradeCommand>();
        for (int i = 0; i < 80; i++)
            buyers.add(TradeCommand.order(market(0), actor(2 * (i % 5) + 1), "take-" + i, YES, BUY, 50, 1));
        var sellers = new ArrayList<TradeCommand>();
        for (int i = 0; i < 20; i++) sellers.add(asks.get(2 * i));
        var sweep = TradeCommand.order(market(0), actor(9), "sweep", YES, BUY, 52, 66);
        return List.of(
                new LiquidityWorkload("buyers", 10, 1, List.of(bids), 0, 0, false),
                new LiquidityWorkload("sellers", 10, 1, List.of(asks), 0, 0, false),
                new LiquidityWorkload("competition", 10, 1, List.of(sellers, buyers), 20, 40, false),
                new LiquidityWorkload("sweep", 10, 1, List.of(levels, List.of(sweep)), 66, 67, false),
                balanced(10, 100, 1, false), balanced(10, 100, 10, true));
    }

    static List<LiquidityWorkload> extended() {
        return List.of(balanced(50, 1000, 1, false), balanced(50, 1000, 10, false),
                balanced(50, 1000, 1, true), balanced(100, 5000, 10, false),
                balanced(250, 10000, 10, false),
                balanced(500, 50000, 25, false), balanced(1000, 100000, 50, false));
    }

    void seed(TradingScenario scenario) {
        var db = scenario.db;
        // Fixtures are confined to this disposable schema. Grants are paired with issuance postings.
        db.sql("insert into trader(id, eligible) select 'bench-user-' || i, true from generate_series(0, :last) i")
                .param("last", traders - 1).update();
        db.sql("insert into credit_account(id, balance) select 'available/' || id, 10000 from trader where id like 'bench-user-%'").update();
        db.sql("insert into credit_account(id) select 'reserved/' || id from trader where id like 'bench-user-%'").update();
        db.sql("update credit_account set balance = balance - :total where id = 'issuance'").param("total", traders * 10000).update();
        db.sql("""
                insert into credit_journal(debit_account, credit_account, amount, reason)
                select 'issuance', 'available/' || id, 10000, 'FIXTURE_GRANT'
                from trader where id like 'bench-user-%' order by id
                """).update();
        db.sql("""
                insert into market(id, category, question, closes_at, publication_state)
                select 'bench-market-' || i, 'SPORTS', 'Synthetic benchmark ' || i, '2100-01-01 00:00:00+00', 'OPEN'
                from generate_series(0, :last) i
                """).param("last", markets - 1).update();
        db.sql("insert into credit_account(id) select 'collateral/' || id from market where id like 'bench-market-%'").update();
    }

    void mint(TradingEngine engine) {
        record Owner(String market, String trader) {}
        Map<Owner, Long> inventory = new LinkedHashMap<>();
        for (var phase : phases) for (var order : phase) {
            if (order.side() == SELL)
                inventory.merge(new Owner(order.market(), order.actor()), order.quantity(), Math::addExact);
        }
        inventory.forEach((owner, quantity) ->
                engine.execute(TradeCommand.pairs(owner.market(), owner.trader(), MINT, "mint", quantity)));
    }
}
