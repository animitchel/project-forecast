package com.projectforecast;

import java.time.Clock;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.projectforecast.OrderBook.Order;
import com.projectforecast.TradeCommand.Operation;
import com.projectforecast.TradeCommand.Outcome;
import com.projectforecast.TradeCommand.Side;

import static com.projectforecast.CreditLedger.available;
import static com.projectforecast.CreditLedger.collateral;
import static com.projectforecast.CreditLedger.reserved;
import static com.projectforecast.TradeCommand.require;

@Service
public class TradingEngine {
    private static final long PAIR_VALUE = 100;
    private final JdbcClient db;
    private final CreditLedger ledger;
    private final OrderBook book;
    private final Clock clock;
    private final PilotPolicy pilot;

    TradingEngine(JdbcClient db, CreditLedger ledger, OrderBook book, Clock clock, PilotPolicy pilot) {
        this.db = db;
        this.ledger = ledger;
        this.book = book;
        this.clock = clock;
        this.pilot = pilot;
    }

    @Transactional
    public long execute(TradeCommand command) {
        String marketId = command.market();
        Market market = lockMarket(marketId);
        if (command.operation() != Operation.CLOSE) {
            require(market.pilotOnly() == pilot.isMember(command.actor()), "Unknown market");
        }
        var previous = withRequest(db.sql("""
                select outcome, side, price, quantity, order_sequence, result from trade_command
                where market_id = :market and actor = :actor and operation = :operation and request_key = :key
                """), command).query((row, index) -> new Previous(
                row.getString("outcome"), row.getString("side"), row.getInt("price"),
                row.getLong("quantity"), row.getLong("order_sequence"), row.getLong("result"))).optional();
        if (previous.isPresent()) {
            return previous.orElseThrow().resultFor(command);
        }

        boolean newActivity = command.operation() != Operation.CANCEL && command.operation() != Operation.CLOSE;
        PilotPolicy.Window window = market.pilotOnly() && newActivity ? pilot.lockForTrade() : null;
        List<Order> affected = switch (command.operation()) {
            case ORDER -> executableMakers(command);
            case CLOSE -> book.open(marketId);
            default -> List.of();
        };
        lockTraders(command, affected);
        Instant now = clock.instant().truncatedTo(ChronoUnit.MICROS);
        if (window != null) {
            require(pilot.configured() && window.active(now) && !window.paused()
                    && pilot.acceptedCurrentPolicy(command.actor()), "Pilot trading is unavailable");
        }
        switch (command.operation()) {
            case MINT, MERGE, ORDER -> require(!market.closed() && now.isBefore(market.cutoff()), "Market is closed");
            case CLOSE -> require(!now.isBefore(market.cutoff()), "Market cutoff has not passed");
            case CANCEL -> { /* Cancellation only releases assets, including after cutoff. */ }
        }

        long sequence = Math.incrementExact(market.sequence());
        long result = switch (command.operation()) {
            case MINT, MERGE -> pairs(command, sequence);
            case ORDER -> trade(command, sequence, affected);
            case CANCEL -> release(marketId, sequence, book.owned(marketId, command.orderSequence(), command.actor()));
            case CLOSE -> close(marketId, sequence, affected);
        };
        record(command, sequence, result, now);
        return result;
    }

    private Market lockMarket(String id) {
        return db.sql("""
                select closes_at, closed, sequence, pilot_only from market
                where id = :id and publication_state = 'OPEN' for update
                """)
                .param("id", id).query((row, index) -> new Market(
                        row.getObject("closes_at", OffsetDateTime.class).toInstant(),
                        row.getBoolean("closed"), row.getLong("sequence"), row.getBoolean("pilot_only"))).optional()
                .orElseThrow(() -> new TradeCommand.RejectedCommand("Unknown market"));
    }

    private List<Order> executableMakers(TradeCommand command) {
        List<Order> makers = new ArrayList<>();
        long unfilled = command.quantity();
        for (Order maker : book.crossing(command)) {
            require(!maker.actor().equals(command.actor()), "Order would self-trade");
            makers.add(maker);
            unfilled -= Math.min(unfilled, maker.remaining());
            if (unfilled == 0) {
                break;
            }
        }
        return makers;
    }

    private void lockTraders(TradeCommand command, List<Order> affected) {
        Set<String> actors = new HashSet<>();
        actors.add(command.actor());
        affected.forEach(order -> actors.add(order.actor()));
        // Acquire the same row locks across markets, including on the receiving side of a fill.
        List<Trader> traders = db.sql("select id, eligible from trader where id in (:ids) order by id for update")
                .param("ids", actors).query((row, index) -> new Trader(row.getString("id"),
                        row.getBoolean("eligible"))).list();
        require(traders.size() == actors.size(), "Unknown fixture account");
        if (command.operation() == Operation.CLOSE) {
            require(command.actor().equals("maintenance"), "Maintenance actor required");
        } else {
            require(traders.stream().allMatch(Trader::eligible), "Fixture account is ineligible");
        }
    }

    private long pairs(TradeCommand command, long sequence) {
        String market = command.market();
        String participant = available(command.actor());
        long credits = Math.multiplyExact(PAIR_VALUE, command.quantity());
        boolean mint = command.operation() == Operation.MINT;
        long shareChange = mint ? command.quantity() : -command.quantity();
        book.shares(market, command.actor(), Outcome.YES, shareChange, 0);
        book.shares(market, command.actor(), Outcome.NO, shareChange, 0);
        ledger.transfer(market, sequence, mint ? participant : collateral(market),
                mint ? collateral(market) : participant, credits, command.operation().name());
        return command.quantity();
    }

    private long trade(TradeCommand command, long sequence, List<Order> makers) {
        String market = command.market();
        String actor = command.actor();
        long remaining = command.quantity();
        if (command.side() == Side.BUY) {
            ledger.transfer(market, sequence, available(actor), reserved(actor),
                    Math.multiplyExact(command.price(), remaining), "BUY_RESERVE");
        } else {
            book.shares(market, actor, command.outcome(), -remaining, remaining);
        }

        Order taker = book.insert(command, sequence);
        for (Order maker : makers) {
            long quantity = Math.min(remaining, maker.remaining());
            remaining -= quantity;
            Order buyer = taker.side() == Side.BUY ? taker : maker;
            Order seller = taker.side() == Side.SELL ? taker : maker;
            ledger.transfer(market, sequence, reserved(buyer.actor()), available(seller.actor()),
                    Math.multiplyExact(maker.price(), quantity), "FILL");
            ledger.transfer(market, sequence, reserved(buyer.actor()), available(buyer.actor()),
                    Math.multiplyExact(buyer.price() - maker.price(), quantity), "PRICE_IMPROVEMENT");
            book.shares(market, seller.actor(), seller.outcome(), 0, -quantity);
            book.shares(market, buyer.actor(), buyer.outcome(), quantity, 0);
            book.fill(market, taker, maker, quantity, remaining);
        }
        return sequence;
    }

    private long release(String market, long sequence, Order order) {
        if (order.remaining() == 0) {
            return 0;
        }
        if (order.side() == Side.BUY) {
            ledger.transfer(market, sequence, reserved(order.actor()), available(order.actor()),
                    Math.multiplyExact(order.price(), order.remaining()), "BUY_RELEASE");
        } else {
            book.shares(market, order.actor(), order.outcome(), order.remaining(), -order.remaining());
        }
        book.cancel(market, order);
        return order.remaining();
    }

    private long close(String market, long sequence, List<Order> openOrders) {
        for (Order order : openOrders) {
            release(market, sequence, order);
        }
        db.sql("update market set closed = true where id = :market").param("market", market).update();
        return openOrders.size();
    }

    private void record(TradeCommand command, long sequence, long result, Instant now) {
        db.sql("update market set sequence = :sequence where id = :market")
                .param("sequence", sequence).param("market", command.market()).update();
        withRequest(db.sql("""
                insert into trade_command(market_id, sequence, actor, operation, request_key,
                                          outcome, side, price, quantity, order_sequence, accepted_at, result)
                values (:market, :sequence, :actor, :operation, :key,
                        :outcome, :side, :price, :quantity, :order, :accepted, :result)
                """), command).param("sequence", sequence).param("outcome", name(command.outcome()))
                .param("side", name(command.side())).param("price", command.price()).param("quantity", command.quantity())
                .param("order", command.orderSequence()).param("accepted", now.atOffset(ZoneOffset.UTC))
                .param("result", result).update();
    }

    private static JdbcClient.StatementSpec withRequest(JdbcClient.StatementSpec query, TradeCommand command) {
        return query.param("market", command.market()).param("actor", command.actor())
                .param("operation", command.operation().name()).param("key", command.key());
    }

    private static String name(Enum<?> value) {
        return value == null ? "" : value.name();
    }

    private record Market(Instant cutoff, boolean closed, long sequence, boolean pilotOnly) {}
    private record Trader(String id, boolean eligible) {}

    private record Previous(String outcome, String side, int price, long quantity, long order, long result) {
        long resultFor(TradeCommand command) {
            require(outcome.equals(name(command.outcome())) && side.equals(name(command.side()))
                    && price == command.price() && quantity == command.quantity() && order == command.orderSequence(),
                    "Request key already used with different inputs");
            return result;
        }
    }
}
