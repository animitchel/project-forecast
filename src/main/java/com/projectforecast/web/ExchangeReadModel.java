package com.projectforecast.web;

import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.OffsetDateTime;
import java.util.List;

import com.projectforecast.PilotPolicy;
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
    static final String MARKETS = """
            select m.id, m.category, m.question, m.closes_at,
                case when m.closed or m.closes_at <= :now then 'CLOSED' else 'OPEN' end as status,
                exists(select 1 from resolution_terms t where t.market_id = m.id) as automatic,
                (select occurred_at from staff_market_audit where market_id = m.id and state = 'OPEN') as opened_at,
                (select coalesce(sum(quantity), 0)::bigint from trade_fill where market_id = m.id) as volume,
                case when not m.closed and m.closes_at > :now then quotes.yes_ask end as yes_ask,
                case when not m.closed and m.closes_at > :now then quotes.no_ask end as no_ask
            from market m cross join lateral (
                select min(price) filter (where outcome = 'YES') as yes_ask,
                       min(price) filter (where outcome = 'NO') as no_ask
                from trade_order where market_id = m.id and status = 'OPEN' and side = 'SELL'
            ) quotes where m.publication_state = 'OPEN' and m.pilot_only = :pilot
            """;
    private final JdbcClient db;
    private final Clock clock;
    private final PilotPolicy pilot;

    ExchangeReadModel(JdbcClient db, Clock clock, PilotPolicy pilot) {
        this.db = db;
        this.clock = clock;
        this.pilot = pilot;
    }

    public List<Market> markets(String actor) {
        return db.sql(MARKETS + " order by category, id").param("now", OffsetDateTime.now(clock))
                .param("pilot", pilot.isMember(actor))
                .query(Market.class).list();
    }

    record Daily(LocalDate day, String outcome, long fills, String shares, String buyShares, String turnover, int low, int high) {}
    record Trends(OffsetDateTime asOf, List<Daily> days) {}

    public Trends trends(String id, String actor) {
        boolean available = db.sql("""
                select exists(select 1 from market m, trader t join web_account w on w.trader_id=t.id
                    where t.id=:actor and t.eligible and w.role='TRADER'
                      and m.id=:id and m.publication_state='OPEN' and not m.pilot_only)
                """).param("id", id).param("actor", actor).query(Boolean.class).single();
        if (!available) throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        var now = OffsetDateTime.ofInstant(clock.instant(), ZoneOffset.UTC);
        var start = now.toLocalDate().minusDays(29).atStartOfDay().atOffset(ZoneOffset.UTC);
        var days = db.sql("""
                select (c.accepted_at at time zone 'UTC')::date as day, c.outcome,
                       count(*) as fills, sum(f.quantity)::text as shares,
                       coalesce(sum(f.quantity) filter (where c.side='BUY'),0)::text as buy_shares,
                       sum(f.price::numeric * f.quantity)::text as turnover,
                       min(f.price) as low, max(f.price) as high
                from trade_fill f join trade_command c
                  on c.market_id=f.market_id and c.sequence=f.taker_sequence
                where f.market_id=:id and c.accepted_at between :start and :now
                group by 1,2 order by 1,2
                """).param("id", id).param("start", start).param("now", now).query(Daily.class).list();
        return new Trends(now, days);
    }

    public MarketDetail market(String id, String actor) {
        boolean member = pilot.isMember(actor);
        Market market = db.sql(MARKETS + " and m.id = :id").param("id", id)
                .param("now", OffsetDateTime.now(clock)).param("pilot", member).query(Market.class).optional()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Market not found"));
        List<Level> levels = market.status().equals("CLOSED") ? List.of() : db.sql("""
                select outcome, side, price, sum(remaining)::bigint as quantity
                from trade_order where market_id = :id and status = 'OPEN'
                group by outcome, side, price
                order by outcome, side, case when side = 'BUY' then -price else price end
                """).param("id", id).query(Level.class).list();
        Rule rule = db.sql("select version, evidence_source, rule_text from market_rule where market_id = :id")
                .param("id", id).query(Rule.class).single();
        var settlementTerms = db.sql("select winning_payout, void_payout from resolution_terms where market_id = :id")
                .param("id", id).query(PayoutTerms.class).optional().orElse(null);
        var prints = db.sql("""
                select c.accepted_at, c.outcome, f.price, f.quantity
                from trade_fill f join trade_command c
                    on c.market_id = f.market_id and c.sequence = f.taker_sequence
                where f.market_id = :id
                order by f.taker_sequence desc,
                    case when c.side = 'BUY' then -f.price else f.price end, f.maker_sequence desc
                limit 100
                """).param("id", id).query(Print.class).list();
        var lastTrade = prints.isEmpty() ? null : prints.getFirst().acceptedAt();
        var window = pilot.status();
        boolean paused = member && (!pilot.configured() || !window.active(clock.instant()) || window.paused());
        return new MarketDetail(market, levels, rule, lastTrade, paused, settlementTerms, prints);
    }

    public List<Position> positions(String actor) {
        return db.sql("""
                select p.market_id, m.question, p.outcome, p.available, p.reserved,
                    m.category, terms.winning_payout, terms.void_payout,
                    exists(select 1 from resolution_review r where r.market_id=p.market_id and r.step='FINAL') as finalized,
                    buys.cost, buys.acquired,
                    case when not m.closed and m.closes_at > :now and p.available > 0 and p.reserved = 0
                         and top_bid.depth >= p.available and not top_bid.own
                         then top_bid.price * p.available end as bid_value
                from position p join market m on m.id = p.market_id
                left join resolution_terms terms on terms.market_id=p.market_id
                cross join lateral (
                    select sum(f.price * f.quantity)::bigint as cost, sum(f.quantity)::bigint as acquired
                    from trade_order o join trade_fill f on f.market_id = o.market_id
                        and o.sequence in (f.taker_sequence, f.maker_sequence)
                    where o.trader_id = p.trader_id and o.market_id = p.market_id
                        and o.outcome = p.outcome and o.side = 'BUY'
                ) buys
                left join lateral (
                    select price, sum(remaining) as depth, bool_or(trader_id = p.trader_id) as own
                    from trade_order where market_id = p.market_id and outcome = p.outcome
                        and status = 'OPEN' and side = 'BUY'
                    group by price order by price desc limit 1
                ) top_bid on true
                where p.trader_id = :actor and (p.available > 0 or p.reserved > 0)
                order by m.question, p.market_id, p.outcome
                """).param("actor", actor).param("now", OffsetDateTime.now(clock)).query(Position.class).list();
    }

    public Portfolio portfolio(String actor) {
        long available = balance("available/" + actor);
        long reserved = balance("reserved/" + actor);
        var positions = positions(actor);
        List<OpenOrder> orders = db.sql("""
                select o.market_id, m.question, o.sequence, o.outcome, o.side, o.price, o.quantity, o.remaining
                from trade_order o join market m on m.id = o.market_id
                where o.trader_id = :actor and o.status = 'OPEN'
                order by m.question, o.market_id, o.sequence
                """).param("actor", actor).query(OpenOrder.class).list();
        List<Fill> fills = db.sql("""
                select f.market_id, m.question, c.accepted_at, o.side, o.outcome, f.price, f.quantity
                from trade_fill f
                join market m on m.id = f.market_id
                join trade_command c on c.market_id = f.market_id and c.sequence = f.taker_sequence
                join trade_order o on o.market_id = f.market_id and o.sequence in (f.taker_sequence, f.maker_sequence)
                where o.trader_id = :actor
                order by c.audit_id desc, f.maker_sequence desc limit 25
                """).param("actor", actor).query(Fill.class).list();
        return new Portfolio(available, reserved, positions, orders, fills, closedOrders(actor), performance(actor));
    }

    // Net movement across both participant accounts. Reserve transfers cancel and grants have no market.
    private List<Performance> performance(String actor) {
        return db.sql("""
                select m.id as market_id, m.question,
                    sum((case when j.credit_account in (:available, :reserved) then j.amount else 0 end)
                      - (case when j.debit_account in (:available, :reserved) then j.amount else 0 end))::bigint as net,
                    not exists(select 1 from position p where p.market_id = m.id and p.trader_id = :actor
                        and (p.available > 0 or p.reserved > 0))
                    and not exists(select 1 from trade_order o where o.market_id = m.id
                        and o.trader_id = :actor and o.status = 'OPEN') as complete
                from credit_journal j
                left join settlement_item i on i.id = j.settlement_item_id
                join market m on m.id = coalesce(j.market_id, i.market_id)
                where m.pilot_only = :pilot and (j.debit_account in (:available, :reserved)
                    or j.credit_account in (:available, :reserved))
                group by m.id, m.question order by max(j.id) desc
                """).param("actor", actor).param("pilot", pilot.isMember(actor))
                .param("available", "available/" + actor).param("reserved", "reserved/" + actor)
                .query(Performance.class).list();
    }

    public ActivityPage activity(String actor, Long before, Long maker) {
        if ((before == null) != (maker == null) || before != null && (before < 1 || maker < 0)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid activity cursor");
        }
        // An incoming order can produce many fills in one command. Zero identifies its order row.
        var entries = db.sql("""
                with activity as (
                    select o.market_id, o.sequence, o.side, o.outcome, o.price, o.quantity, o.status as kind,
                        c.audit_id, c.accepted_at, 0::bigint as maker
                    from trade_order o join trade_command c on c.market_id = o.market_id and c.sequence = o.sequence
                    where o.trader_id = :actor
                    union all
                    select o.market_id, o.sequence, o.side, o.outcome, f.price, f.quantity, 'EXECUTION',
                        c.audit_id, c.accepted_at, f.maker_sequence
                    from trade_fill f join trade_command c on c.market_id = f.market_id and c.sequence = f.taker_sequence
                    join trade_order o on o.market_id = f.market_id and o.sequence in (f.taker_sequence, f.maker_sequence)
                    where o.trader_id = :actor
                )
                select a.market_id, m.question, a.sequence, a.side, a.outcome, a.price, a.quantity, a.kind,
                       a.accepted_at, a.audit_id::text as cursor_id, a.maker::text as cursor_maker
                from activity a join market m on m.id = a.market_id
                where m.pilot_only = :pilot and (a.audit_id, a.maker) < (:before, :maker)
                order by a.audit_id desc, a.maker desc limit 26
                """).param("actor", actor).param("pilot", pilot.isMember(actor))
                .param("before", before == null ? Long.MAX_VALUE : before)
                .param("maker", maker == null ? Long.MAX_VALUE : maker).query(Activity.class).list();
        return new ActivityPage(entries.subList(0, Math.min(25, entries.size())), entries.size() > 25);
    }

    private List<ClosedOrder> closedOrders(String actor) {
        return db.sql("""
                with recent as (
                    select o.market_id, o.sequence, m.question, o.outcome, o.side, o.price, o.quantity, o.status,
                        c.accepted_at, c.audit_id
                    from trade_order o
                    join market m on m.id = o.market_id
                    join trade_command c on c.market_id = o.market_id and c.sequence = o.sequence
                    where o.trader_id = :actor and m.pilot_only = :pilot and o.status in ('FILLED', 'CANCELLED')
                    order by c.audit_id desc limit 25
                )
                select o.market_id, o.sequence, o.question, o.accepted_at, o.outcome, o.side, o.price, o.quantity,
                    o.status, f.filled, o.quantity - f.filled as cancelled
                from recent o
                cross join lateral (
                    select coalesce(sum(quantity), 0)::bigint as filled
                    from trade_fill
                    where market_id = o.market_id and (maker_sequence = o.sequence or taker_sequence = o.sequence)
                ) f
                order by o.audit_id desc
                """).param("actor", actor).param("pilot", pilot.isMember(actor)).query(ClosedOrder.class).list();
    }

    public Journal journal(String actor, long before) {
        if (before < 1) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid history cursor");
        }
        var items = db.sql("""
                select j.id::text as id, m.question, coalesce(c.accepted_at, r.redeemed_at, p.accepted_at) as accepted_at, j.reason,
                    case when j.credit_account = :available then j.amount
                         when j.debit_account = :available then -j.amount else 0 end as available_delta,
                    case when j.credit_account = :reserved then j.amount
                         when j.debit_account = :reserved then -j.amount else 0 end as reserved_delta
                from credit_journal j
                left join settlement_item i on i.id = j.settlement_item_id
                left join settlement_redemption r on r.item_id = i.id
                left join pilot_member p on p.trader_id = j.pilot_trader_id
                left join market m on m.id = coalesce(j.market_id, i.market_id)
                left join trade_command c on c.market_id = j.market_id and c.sequence = j.command_sequence
                where j.id < :before and (j.debit_account in (:available, :reserved)
                    or j.credit_account in (:available, :reserved))
                order by j.id desc limit 26
                """).param("available", "available/" + actor).param("reserved", "reserved/" + actor)
                .param("before", before).query(JournalEntry.class).list();
        return items.size() > 25
                ? new Journal(items.subList(0, 25), items.get(24).id())
                : new Journal(items, null);
    }

    public SettlementHistory settlements(String actor, long before) {
        if (before < 1) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid settlement history cursor");
        }
        var items = db.sql("""
                select i.id::text as id, m.question, i.outcome, p.outcome as final_outcome,
                    b.version, i.quantity, i.payout as planned_credits,
                    case when r.item_id is not null then coalesce(j.amount, 0) end as received_credits,
                    r.redeemed_at,
                    case when r.item_id is not null then 'REDEEMED'
                         when b.status = 'FAILED' then 'BLOCKED' else 'PENDING' end as status
                from settlement_item i
                join market m on m.id = i.market_id
                join settlement_batch b on b.market_id = i.market_id
                join resolution_proposal p on p.market_id = b.market_id and p.version = b.version
                left join settlement_redemption r on r.item_id = i.id
                left join credit_journal j on j.settlement_item_id = i.id and j.credit_account = :available
                where i.trader_id = :actor and m.pilot_only = :pilot and i.id < :before
                order by i.id desc limit 26
                """).param("actor", actor).param("available", "available/" + actor)
                .param("pilot", pilot.isMember(actor)).param("before", before).query(SettlementReceipt.class).list();
        return items.size() > 25
                ? new SettlementHistory(items.subList(0, 25), items.get(24).id())
                : new SettlementHistory(items, null);
    }

    private long balance(String account) {
        return db.sql("select balance from credit_account where id = :account").param("account", account)
                .query(Long.class).single();
    }

    record Market(String id, String category, String question, OffsetDateTime closesAt, String status,
                  boolean automatic, OffsetDateTime openedAt, long volume, Integer yesAsk, Integer noAsk) {}
    record Execution(String marketId, OffsetDateTime acceptedAt, String outcome, int price, long quantity) {}

    List<Execution> executions(String actor) {
        return db.sql("""
                select m.id as market_id, c.accepted_at, c.outcome, f.price, f.quantity
                from trade_fill f join trade_command c
                    on c.market_id = f.market_id and c.sequence = f.taker_sequence
                join market m on m.id = f.market_id
                where m.publication_state = 'OPEN' and m.pilot_only = :pilot
                order by c.accepted_at desc, m.id, f.taker_sequence desc,
                    case when c.side = 'BUY' then -f.price else f.price end, f.maker_sequence desc
                limit 20
                """).param("pilot", pilot.isMember(actor)).query(Execution.class).list();
    }

    record Print(OffsetDateTime acceptedAt, String outcome, int price, long quantity) {}
    record Level(String outcome, String side, int price, long quantity) {}
    record Rule(int version, String evidenceSource, String ruleText) {}
    record PayoutTerms(int winningPayout, int voidPayout) {}
    record MarketDetail(Market market, List<Level> levels, Rule rule, OffsetDateTime lastTrade, boolean tradingPaused,
                        PayoutTerms settlementTerms, List<Print> prints) {}
    record Position(String marketId, String question, String outcome, long available, long reserved,
                    Long cost, Long acquired, Long bidValue, String category, Integer winningPayout,
                    Integer voidPayout, boolean finalized) {}
    record Performance(String marketId, String question, long net, boolean complete) {}
    record Activity(String marketId, String question, long sequence, String side, String outcome,
                    int price, long quantity, String kind, OffsetDateTime acceptedAt, String cursorId, String cursorMaker) {}
    record ActivityPage(List<Activity> entries, boolean more) {}
    record OpenOrder(String marketId, String question, long sequence, String outcome, String side,
                     int price, long quantity, long remaining) {}
    record Fill(String marketId, String question, OffsetDateTime acceptedAt, String side, String outcome,
                int price, long quantity) {}
    record ClosedOrder(String marketId, long sequence, String question, OffsetDateTime acceptedAt, String outcome,
                       String side, int price, long quantity, String status, long filled, long cancelled) {}
    record Portfolio(long available, long reserved, List<Position> positions, List<OpenOrder> orders, List<Fill> fills,
                     List<ClosedOrder> closedOrders, List<Performance> performance) {}
    record JournalEntry(String id, String question, OffsetDateTime acceptedAt, String reason, long availableDelta,
                        long reservedDelta) {}
    record Journal(List<JournalEntry> entries, String nextBefore) {}
    record SettlementReceipt(String id, String question, String outcome, String finalOutcome, int version,
                             long quantity, long plannedCredits, Long receivedCredits, OffsetDateTime redeemedAt,
                             String status) {}
    record SettlementHistory(List<SettlementReceipt> entries, String nextBefore) {}
}
