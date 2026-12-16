package com.projectforecast.web;

import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;

import org.springframework.jdbc.core.simple.JdbcClient;
import static com.projectforecast.web.RehearsalScore.*;

/** Paired alternatives for the synthetic bid pulls, incoming buys and waiting bids only. */
final class LiquidityShadowEvaluator implements BlindRehearsalTest.Observer {
    enum Method { SCANNER, TOTAL, AVERAGE, SIZE, DEPTH, GAP, CONTEXT, COMBINED, KEEP_WAITS }
    enum Coverage { OBSERVED, GAP, RECOVERABLE, INDETERMINATE, RECOVERED }

    record Evidence(String market, String outcome, int second, int age, boolean missing,
                    long prior, long withinLimit, long totalBids, long units, long cost,
                    Integer bid, Integer ask, long waitSeconds) {
        Coverage coverage() {
            if (age > 300) return prior > 0 ? Coverage.RECOVERABLE : Coverage.INDETERMINATE;
            if (!missing) return Coverage.OBSERVED;
            return age == 0 ? Coverage.RECOVERED : Coverage.GAP;
        }

        boolean loss() {
            return prior - withinLimit >= 5 && 2 * withinLimit <= prior;
        }

        boolean contextualWait() {
            return waitSeconds >= 300 && (units > 0 || (bid != null && ask != null && ask - bid <= 4));
        }

        boolean sweep(Method method) {
            return switch (method) {
                case AVERAGE -> units > 0 && cost >= 3 * units;
                case SIZE -> cost >= 15 && cost >= 2 * units;
                case TOTAL, COMBINED, KEEP_WAITS -> cost >= 15;
                default -> false;
            };
        }

        Signal signal(String kind) {
            return new Signal(market, outcome, kind.equals("WITHDRAWAL") ? "SELL" : "BUY", kind);
        }
    }

    private final List<Evidence> rows = new ArrayList<>();
    List<Evidence> evidence() { return List.copyOf(rows); }

    // The fixtures cancel bids at one original limit per interval. Read the live book at the
    // scan boundary. No later restoration, answer key, scenario name or alert enters this query.
    @Override public void capture(JdbcClient db, Instant start, int tick) {
        if (tick < 900) return; // No eligible windows before the third interval in these plans.
        rows.addAll(db.sql("""
                with orders as (
                    select o.*, c.accepted_at from trade_order o join trade_command c using (market_id, sequence)
                    join market m on m.id = o.market_id
                    where not m.closed and m.closes_at > :now and m.id like 'book-%'
                ), pulls as (
                    select o.market_id, o.outcome, max(o.price) as lim, sum(c.result) as removed,
                           min(c.sequence) as first_pull
                    from orders o join trade_command c on c.market_id=o.market_id and c.order_sequence=o.sequence
                    where c.operation='CANCEL' and o.side='BUY' and c.result>0 and c.accepted_at>:since
                    group by o.market_id,o.outcome
                ), fills as (
                    select o.market_id,o.outcome,f.quantity,f.price,
                           min(f.price) over(partition by o.market_id,o.sequence) as best
                    from orders o join trade_fill f on f.market_id=o.market_id and f.taker_sequence=o.sequence
                    where o.side='BUY' and o.accepted_at>:since
                ), costs as (
                    select market_id,outcome,sum(quantity) as units,sum(quantity*(price-best)) as cost
                    from fills group by market_id,outcome
                ), books as (
                    select o.market_id,o.outcome,
                           max(price) filter(where side='BUY' and status='OPEN') as bid,
                           min(price) filter(where side='SELL' and status='OPEN') as ask,
                           coalesce(sum(remaining) filter(where side='BUY' and status='OPEN'),0) as depth,
                           coalesce(sum(remaining) filter(where side='BUY' and status='OPEN' and price>=lim),0) as executable,
                           coalesce(sum(remaining) filter(where side='BUY' and status='OPEN' and price>=lim
                                    and sequence<first_pull),0) + coalesce(max(removed),0) as prior
                    from orders o left join pulls using(market_id,outcome) group by o.market_id,o.outcome
                ), samples as (
                    select market_id,outcome,max(observed_at) as latest,count(*) as n
                    from liquidity_sample where observed_at>:previous group by market_id,outcome
                )
                select b.*,coalesce(c.units,0) as units,coalesce(c.cost,0) as cost,
                       coalesce(extract(epoch from (cast(:now as timestamptz)-s.latest)),601) as age,
                       coalesce(s.n,0)<2 as missing,
                       (select extract(epoch from (cast(:now as timestamptz)-min(o.accepted_at))) from orders o
                        where o.market_id=b.market_id and o.outcome=b.outcome and o.side='BUY' and o.price=b.bid
                        and o.status='OPEN' and o.quantity=o.remaining) as waited
                from books b left join costs c using(market_id,outcome) left join samples s using(market_id,outcome)
                order by b.market_id,b.outcome
                """).param("now", start.plusSeconds(tick).atOffset(ZoneOffset.UTC))
                .param("since", start.plusSeconds(tick - 300).atOffset(ZoneOffset.UTC))
                .param("previous", start.plusSeconds(tick - 600).atOffset(ZoneOffset.UTC))
                .query((r, i) -> new Evidence(r.getString("market_id"), r.getString("outcome"), tick,
                        r.getInt("age"), r.getBoolean("missing"), r.getLong("prior"), r.getLong("executable"),
                        r.getLong("depth"), r.getLong("units"), r.getLong("cost"), r.getObject("bid", Integer.class),
                        r.getObject("ask", Integer.class), r.getLong("waited"))).list());
    }

    List<Alert> compare(Method method, List<Alert> scanner) {
        if (method == Method.SCANNER) return scanner;
        boolean combined = method == Method.COMBINED || method == Method.KEEP_WAITS;
        var result = new ArrayList<Alert>();
        for (var alert : scanner) {
            var signal = alert.signal();
            if (signal.rule().equals("SLIPPAGE") && signal.side().equals("BUY")
                    && (combined || method == Method.TOTAL || method == Method.SIZE || method == Method.AVERAGE)) continue;
            if (signal.rule().equals("WAITING") && (method == Method.CONTEXT || method == Method.COMBINED)) {
                var row = rows.stream().filter(e -> e.second == alert.second() && e.signal("WAITING").equals(signal))
                        .findFirst().orElseThrow();
                if (!row.contextualWait()) continue;
            }
            result.add(alert);
        }
        for (var row : rows) {
            if (row.sweep(method)) add(result, row.signal("SLIPPAGE"), row.second);
            boolean stale = row.age > 300;
            if (row.loss() && (combined || (stale ? method == Method.GAP : method == Method.DEPTH))) {
                add(result, row.signal("WITHDRAWAL"), row.second);
            }
        }
        return result;
    }

    private static void add(List<Alert> result, Signal signal, int second) {
        if (result.stream().noneMatch(a -> a.signal().equals(signal) && a.second() == second))
            result.add(new Alert(-1L - result.size(), signal, second, "PENDING", -1, -1, "NONE"));
    }
}
