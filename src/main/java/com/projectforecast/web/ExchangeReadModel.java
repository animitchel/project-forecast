package com.projectforecast.web;

import java.time.Clock;
import java.time.OffsetDateTime;
import java.util.List;

import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
@Profile("local-web")
@Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
class ExchangeReadModel {
    private static final String MARKETS = """
            select id, category, question, closes_at,
                case when closed or closes_at <= :now then 'CLOSED' else 'OPEN' end as status
            from market
            """;
    private final JdbcClient db;
    private final Clock clock;

    ExchangeReadModel(JdbcClient db, Clock clock) {
        this.db = db;
        this.clock = clock;
    }

    public List<Market> markets() {
        return db.sql(MARKETS + " order by category, id").param("now", OffsetDateTime.now(clock))
                .query(Market.class).list();
    }

    public MarketDetail market(String id) {
        Market market = db.sql(MARKETS + " where id = :id").param("id", id)
                .param("now", OffsetDateTime.now(clock)).query(Market.class).optional()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Market not found"));
        List<Level> levels = market.status().equals("CLOSED") ? List.of() : db.sql("""
                select outcome, side, price, sum(remaining)::bigint as quantity
                from trade_order where market_id = :id and status = 'OPEN'
                group by outcome, side, price
                order by outcome, side, case when side = 'BUY' then -price else price end
                """).param("id", id).query(Level.class).list();
        return new MarketDetail(market, levels);
    }

    public Portfolio portfolio(String actor) {
        long available = balance("available/" + actor);
        long reserved = balance("reserved/" + actor);
        List<Position> positions = db.sql("""
                select p.market_id, m.question, p.outcome, p.available, p.reserved
                from position p join market m on m.id = p.market_id
                where p.trader_id = :actor and (p.available > 0 or p.reserved > 0)
                order by m.question, p.market_id, p.outcome
                """).param("actor", actor).query(Position.class).list();
        List<OpenOrder> orders = db.sql("""
                select o.market_id, m.question, o.sequence, o.outcome, o.side, o.price, o.quantity, o.remaining
                from trade_order o join market m on m.id = o.market_id
                where o.trader_id = :actor and o.status = 'OPEN'
                order by m.question, o.market_id, o.sequence
                """).param("actor", actor).query(OpenOrder.class).list();
        return new Portfolio(available, reserved, positions, orders);
    }

    private long balance(String account) {
        return db.sql("select balance from credit_account where id = :account").param("account", account)
                .query(Long.class).single();
    }

    record Market(String id, String category, String question, OffsetDateTime closesAt, String status) {}
    record Level(String outcome, String side, int price, long quantity) {}
    record MarketDetail(Market market, List<Level> levels) {}
    record Position(String marketId, String question, String outcome, long available, long reserved) {}
    record OpenOrder(String marketId, String question, long sequence, String outcome, String side,
                     int price, long quantity, long remaining) {}
    record Portfolio(long available, long reserved, List<Position> positions, List<OpenOrder> orders) {}
}
