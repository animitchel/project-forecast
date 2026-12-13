package com.projectforecast.web;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Clock;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.Comparator;
import java.util.List;
import java.util.TreeMap;

import com.projectforecast.TradeCommand;
import com.projectforecast.TradeCommand.Outcome;
import com.projectforecast.TradeCommand.Side;

import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.ResultSetExtractor;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
@Profile("local-web")
class ExecutionQuality {
    private final JdbcClient db;
    private final JdbcTemplate jdbc;
    private final Clock clock;

    ExecutionQuality(JdbcClient db, JdbcTemplate jdbc, Clock clock) {
        this.db = db;
        this.jdbc = jdbc;
        this.clock = clock;
    }

    record Quote(long available, long fill, long credits, Integer best, Integer last, Integer next,
                 BigDecimal average, BigDecimal slippage) {}
    record Quality(long orders, long requested, long immediateShares, long immediateFull, long immediatePartial,
                   long completed, long cancelled, BigDecimal expectedPrice, BigDecimal actualPrice,
                   BigDecimal slippage, long multiPriceOrders) {}
    record Gaps(long drops, long recovered, long underFiveMinutes, Long lastRecoveryMillis) {}
    record Report(OffsetDateTime observedAt, Quote quote, Quality quality, Gaps gaps) {}
    private record Market(boolean closed, OffsetDateTime closesAt) {}
    private record Level(int price, long shares) {}

    @GetMapping("/api/staff/market-liquidity/execution")
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ, timeout = 10)
    public Report inspect(@RequestParam String market, @RequestParam Outcome outcome, @RequestParam Side side,
                          @RequestParam int limit, @RequestParam long quantity) {
        if (limit < 1 || limit > 99 || quantity < 1 || quantity > TradeCommand.MAX_QUANTITY) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        }
        var now = OffsetDateTime.now(clock);
        var fixture = db.sql("""
                select closed, closes_at from market
                where id = :market and publication_state = 'OPEN' and not pilot_only
                """).param("market", market).query(Market.class).optional()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
        var replay = new Replay(side, limit, quantity);
        jdbc.query(connection -> {
            var statement = connection.prepareStatement(EVENTS);
            statement.setFetchSize(512);
            statement.setString(1, market);
            statement.setString(2, outcome.name());
            statement.setObject(3, fixture.closesAt());
            return statement;
        }, (ResultSetExtractor<Void>) rows -> {
            replay.apply(rows);
            return null;
        });

        Quote quote = null;
        if (!fixture.closed() && now.isBefore(fixture.closesAt())) {
            var live = db.sql("""
                    select price, sum(remaining)::bigint as shares from trade_order
                    where market_id = :market and outcome = :outcome and side <> :side and status = 'OPEN'
                    group by price
                    """).param("market", market).param("outcome", outcome.name()).param("side", side.name())
                    .query(Level.class).list();
            replay.verify(live);
            quote = replay.walk(limit, quantity);
        }
        return new Report(now, quote, replay.quality(), replay.gaps());
    }

    // An accepted order can take liquidity and later provide it. Each fill is read only at its taker.
    // For a cancellation use the released quantity, never the current remaining field.
    private static final String EVENTS = """
            select c.sequence, c.accepted_at, c.operation, c.result, o.side, o.price, o.quantity, o.status,
                   f.price as fill_price, f.quantity as filled
            from trade_command c
            join trade_order o on o.market_id = c.market_id
              and o.sequence = case when c.operation = 'CANCEL' then c.order_sequence else c.sequence end
            left join trade_fill f on f.market_id = c.market_id and f.taker_sequence = c.sequence
            where c.market_id = ? and o.outcome = ? and c.operation in ('ORDER', 'CANCEL') and c.accepted_at < ?
            order by c.sequence, f.maker_sequence
            """;

    private static BigDecimal average(long credits, long shares) {
        return shares == 0 ? null : BigDecimal.valueOf(credits).divide(BigDecimal.valueOf(shares), 3, RoundingMode.HALF_UP);
    }

    private static final class Replay {
        private final Side side;
        private final int limit;
        private final long quantity;
        // At most 99 price levels, independent of the number of historical orders.
        private final TreeMap<Integer, Long> levels;
        private long available, drops, recovered, brief;
        private OffsetDateTime lostAt;
        private Long lastMillis;
        private long orders, requested, immediate, full, partial, completed, cancelled, multiPrice;
        private long expectedCredits, actualCredits, adverse;

        Replay(Side side, int limit, long quantity) {
            this.side = side;
            this.limit = limit;
            this.quantity = quantity;
            levels = new TreeMap<Integer, Long>(side == Side.BUY ? Comparator.naturalOrder() : Comparator.reverseOrder());
        }

        private boolean eligible(int price, int boundary) {
            return side == Side.BUY ? price <= boundary : price >= boundary;
        }

        private void change(int price, long delta) {
            long shares = Math.addExact(levels.getOrDefault(price, 0L), delta);
            if (shares < 0) throw new IllegalStateException("Inconsistent execution history");
            if (shares == 0) levels.remove(price);
            else levels.put(price, shares);
            if (eligible(price, limit)) available = Math.addExact(available, delta);
        }

        Quote walk(int boundary, long size) {
            long depth = 0, fill = 0, credits = 0;
            Integer best = levels.isEmpty() ? null : levels.firstKey();
            Integer last = null, next = null;
            for (var entry : levels.entrySet()) {
                int price = entry.getKey();
                long shares = entry.getValue();
                boolean crosses = eligible(price, boundary);
                if (crosses) depth = Math.addExact(depth, shares);
                long take = crosses ? Math.min(size - fill, shares) : 0;
                if (take > 0) last = price;
                if (take < shares && next == null) next = price;
                fill += take;
                credits += take * price;
            }
            long cost = fill == 0 ? 0 : Math.abs(credits - best * fill);
            return new Quote(depth, fill, credits, best, last, next, average(credits, fill), average(cost, fill));
        }

        void apply(ResultSet rows) throws SQLException {
            boolean more = rows.next();
            while (more) {
                long sequence = rows.getLong("sequence");
                var at = rows.getObject("accepted_at", OffsetDateTime.class);
                boolean sufficient = available >= quantity;
                boolean incoming = side.name().equals(rows.getString("side"));
                int price = rows.getInt("price");
                long size = rows.getLong("quantity");
                if (rows.getString("operation").equals("CANCEL")) {
                    if (!incoming) change(price, -rows.getLong("result"));
                    more = rows.next();
                } else {
                    String status = rows.getString("status");
                    var expected = incoming ? walk(price, size) : null;
                    long fill = 0, credits = 0;
                    do {
                        long taken = rows.getLong("filled"); // SQL null on an unmatched order becomes zero.
                        if (taken > 0) {
                            int paid = rows.getInt("fill_price");
                            fill += taken;
                            credits += taken * paid;
                            if (incoming) change(paid, -taken);
                        }
                        more = rows.next();
                    } while (more && rows.getLong("sequence") == sequence);
                    if (incoming) record(size, status, expected, fill, credits);
                    else change(price, size - fill);
                }
                // Measure once per atomic command, never between the legs of a sweep.
                if (sufficient && available < quantity) {
                    drops++;
                    lostAt = at;
                } else if (lostAt != null && available >= quantity) {
                    var elapsed = Duration.between(lostAt, at);
                    if (elapsed.isNegative()) throw new IllegalStateException("Inconsistent recovery timestamps");
                    recovered++;
                    lastMillis = elapsed.toMillis();
                    if (elapsed.compareTo(Duration.ofMinutes(5)) < 0) brief++;
                    lostAt = null;
                }
            }
        }

        private void record(long size, String status, Quote expected, long fill, long credits) {
            if (expected.fill() != fill || expected.credits() != credits) {
                throw new IllegalStateException("Execution does not reconcile with the accepted book");
            }
            orders++;
            requested = Math.addExact(requested, size);
            if (status.equals("FILLED")) completed++;
            if (status.equals("CANCELLED")) cancelled++;
            if (fill == 0) return;
            if (fill == size) full++;
            else partial++;
            if (!expected.best().equals(expected.last())) multiPrice++;
            immediate = Math.addExact(immediate, fill);
            expectedCredits = Math.addExact(expectedCredits, expected.credits());
            actualCredits = Math.addExact(actualCredits, credits);
            adverse = Math.addExact(adverse, Math.abs(credits - expected.best() * fill));
        }

        void verify(List<Level> live) {
            if (levels.size() != live.size() || live.stream().anyMatch(l -> levels.getOrDefault(l.price(), 0L) != l.shares())) {
                throw new IllegalStateException("Execution history does not reconcile with live depth");
            }
        }

        Quality quality() {
            return new Quality(orders, requested, immediate, full, partial, completed, cancelled,
                    average(expectedCredits, immediate), average(actualCredits, immediate),
                    average(adverse, immediate), multiPrice);
        }

        Gaps gaps() { return new Gaps(drops, recovered, brief, lastMillis); }
    }
}
