package com.projectforecast;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.List;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import com.projectforecast.TradeCommand.Outcome;
import com.projectforecast.TradeCommand.Side;

import static com.projectforecast.TradeCommand.require;

@Component
class OrderBook {
    private final JdbcClient db;

    OrderBook(JdbcClient db) {
        this.db = db;
    }

    List<Order> crossing(TradeCommand command) {
        return db.sql("""
                select * from trade_order
                where market_id = :market and outcome = :outcome and status = 'OPEN'
                  and ((:buy and side = 'SELL' and price <= :price)
                    or (not :buy and side = 'BUY' and price >= :price))
                order by case when :buy then price else -price end, sequence
                """).param("market", command.market()).param("outcome", command.outcome().name())
                .param("buy", command.side() == Side.BUY).param("price", command.price())
                .query(OrderBook::read).list();
    }

    List<Order> open(String market) {
        return db.sql("select * from trade_order where market_id = :market and status = 'OPEN' order by sequence")
                .param("market", market).query(OrderBook::read).list();
    }

    Order owned(String market, long sequence, String actor) {
        return db.sql("select * from trade_order where market_id = :market and sequence = :sequence and trader_id = :actor")
                .param("market", market).param("sequence", sequence).param("actor", actor)
                .query(OrderBook::read).optional()
                .orElseThrow(() -> new TradeCommand.RejectedCommand("Order not found for actor"));
    }

    Order insert(TradeCommand command, long sequence) {
        db.sql("""
                insert into trade_order(market_id, sequence, trader_id, outcome, side, price, quantity, remaining, status)
                values (:market, :sequence, :actor, :outcome, :side, :price, :quantity, :quantity, 'OPEN')
                """).param("market", command.market()).param("sequence", sequence).param("actor", command.actor())
                .param("outcome", command.outcome().name()).param("side", command.side().name())
                .param("price", command.price()).param("quantity", command.quantity()).update();
        return new Order(sequence, command.actor(), command.outcome(), command.side(), command.price(), command.quantity());
    }

    void fill(String market, Order taker, Order maker, long quantity, long takerRemaining) {
        db.sql("""
                insert into trade_fill(market_id, taker_sequence, maker_sequence, price, quantity)
                values (:market, :taker, :maker, :price, :quantity)
                """).param("market", market).param("taker", taker.sequence()).param("maker", maker.sequence())
                .param("price", maker.price()).param("quantity", quantity).update();
        long makerRemaining = maker.remaining() - quantity;
        update(market, maker, makerRemaining, makerRemaining == 0 ? "FILLED" : "OPEN");
        update(market, taker, takerRemaining, takerRemaining == 0 ? "FILLED" : "OPEN");
    }

    void cancel(String market, Order order) {
        update(market, order, 0, "CANCELLED");
    }

    private void update(String market, Order order, long remaining, String status) {
        db.sql("""
                update trade_order set remaining = :remaining, status = :status
                where market_id = :market and sequence = :sequence
                """).param("market", market).param("sequence", order.sequence())
                .param("remaining", remaining).param("status", status).update();
    }

    void shares(String market, String actor, Outcome outcome, long available, long reserved) {
        db.sql("""
                insert into position(market_id, trader_id, outcome) values (:market, :actor, :outcome)
                on conflict do nothing
                """).param("market", market).param("actor", actor).param("outcome", outcome.name()).update();
        int changed = db.sql("""
                update position set available = available + :available, reserved = reserved + :reserved
                where market_id = :market and trader_id = :actor and outcome = :outcome
                  and available >= greatest(0, -:available) and reserved >= greatest(0, -:reserved)
                """).param("market", market).param("actor", actor).param("outcome", outcome.name())
                .param("available", available).param("reserved", reserved).update();
        require(changed == 1, "Insufficient shares for " + actor);
    }

    private static Order read(ResultSet row, int index) throws SQLException {
        return new Order(row.getLong("sequence"), row.getString("trader_id"),
                Outcome.valueOf(row.getString("outcome")), Side.valueOf(row.getString("side")),
                row.getInt("price"), row.getLong("remaining"));
    }

    record Order(long sequence, String actor, Outcome outcome, Side side, int price, long remaining) {}
}
