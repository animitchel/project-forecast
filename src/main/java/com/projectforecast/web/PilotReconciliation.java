package com.projectforecast.web;

import java.time.Clock;
import java.time.OffsetDateTime;
import java.util.List;

import com.projectforecast.PilotPolicy;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

/** Operator diagnostics only; never changes trading state or repairs the journal. */
@Service
@Profile("local-web")
class PilotReconciliation {
    private final JdbcClient db;
    private final PilotPolicy policy;
    private final Clock clock;

    PilotReconciliation(JdbcClient db, PilotPolicy policy, Clock clock) {
        this.db = db;
        this.policy = policy;
        this.clock = clock;
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public Snapshot snapshot() {
        if (!policy.configured()) return new Snapshot("DISABLED", null, List.of());
        if (policy.status().startsAt() == null) return new Snapshot("NOT_STARTED", null, List.of());
        var checkedAt = OffsetDateTime.now(clock);
        var grants = db.sql("""
                select count(*) * 1000 as expected, coalesce(sum(j.amount), 0)::bigint as actual,
                    count(*) filter (where j.amount is distinct from 1000::bigint
                        or j.debit_account is distinct from 'issuance'
                        or j.credit_account is distinct from 'available/' || m.trader_id) as discrepancies
                from pilot_member m left join credit_journal j on j.pilot_trader_id = m.trader_id
                """).query(Totals.class).single();
        var available = journalTotals("available");
        var reserved = journalTotals("reserved");
        var collateral = journalTotals("collateral");
        long held = available.actual() + reserved.actual() + collateral.actual();
        var buyReserves = db.sql("""
                select count(*) from pilot_member m
                left join credit_account c on c.id = 'reserved/' || m.trader_id
                where c.balance is distinct from (select coalesce(sum(o.price * o.remaining), 0)
                    from trade_order o where o.trader_id = m.trader_id and o.market_id = :market
                        and o.status = 'OPEN' and o.side = 'BUY')
                """).param("market", PilotPolicy.MARKET).query(Long.class).single();
        var sellReserves = db.sql("""
                with expected as (
                    select o.trader_id, o.outcome, sum(o.remaining) as shares
                    from trade_order o join pilot_member m on m.trader_id = o.trader_id
                    where o.market_id = :market and o.side = 'SELL' and o.status = 'OPEN'
                    group by o.trader_id, o.outcome
                ), actual as (
                    select p.trader_id, p.outcome, p.reserved from position p
                    join pilot_member m on m.trader_id = p.trader_id where p.market_id = :market
                )
                select count(*) from expected e full join actual a using (trader_id, outcome)
                where coalesce(e.shares, 0) <> coalesce(a.reserved, 0)
                """).param("market", PilotPolicy.MARKET).query(Long.class).single();
        var collateralMismatch = db.sql("""
                select not exists (
                    select 1 from market m join resolution_terms t on t.market_id = m.id
                    join credit_account c on c.id = 'collateral/' || m.id
                    left join settlement_batch b on b.market_id = m.id
                    where m.id = :market and m.pilot_only and case
                        when b.status in ('PROCESSING', 'SETTLED') or exists (
                            select 1 from settlement_item i where i.market_id = m.id)
                        then c.balance = (select coalesce(sum(i.payout), 0) from settlement_item i
                            where i.market_id = m.id and not exists (
                                select 1 from settlement_redemption r where r.item_id = i.id))
                            and b.collateral = (select coalesce(sum(i.payout), 0) from settlement_item i
                                where i.market_id = m.id)
                        else not exists (
                            select 1 from (values ('YES'), ('NO')) as side(outcome)
                            where c.balance <> t.winning_payout * (select coalesce(sum(p.available + p.reserved), 0)
                                from position p join pilot_member pm on pm.trader_id = p.trader_id
                                where p.market_id = m.id and p.outcome = side.outcome)) end)
                """).param("market", PilotPolicy.MARKET).query(Boolean.class).single();
        var blocked = db.sql("select count(*) from settlement_batch where market_id = :market and status = 'FAILED'")
                .param("market", PilotPolicy.MARKET).query(Long.class).single();
        return new Snapshot("AVAILABLE", checkedAt, List.of(
                credits("Synthetic grants", grants),
                credits("Available credits vs journal", available),
                credits("Reserved credits vs journal", reserved),
                credits("Market collateral vs journal", collateral),
                credits("Cohort credit conservation", new Totals(grants.expected(), held, grants.expected() == held ? 0 : 1)),
                count("Buy reserve mismatches", buyReserves),
                count("Sell share reserve mismatches", sellReserves),
                count("Collateral backing mismatches", collateralMismatch ? 1 : 0),
                count("Blocked settlements", blocked)));
    }

    private Totals journalTotals(String kind) {
        return db.sql("""
                with accounts as (
                    select :kind || '/' || trader_id as id from pilot_member where :kind <> 'collateral'
                    union all select 'collateral/' || :market where :kind = 'collateral'
                ), balances as (
                    select c.balance, coalesce((select sum(amount) from credit_journal where credit_account = a.id), 0)
                        - coalesce((select sum(amount) from credit_journal where debit_account = a.id), 0) as expected
                    from accounts a left join credit_account c on c.id = a.id
                )
                select coalesce(sum(expected), 0)::bigint as expected, coalesce(sum(balance), 0)::bigint as actual,
                    count(*) filter (where balance is distinct from expected) as discrepancies from balances
                """).param("kind", kind).param("market", PilotPolicy.MARKET).query(Totals.class).single();
    }

    private static Check credits(String label, Totals totals) {
        return new Check(label, "credits", totals.expected(), totals.actual(), totals.discrepancies());
    }

    private static Check count(String label, long actual) {
        return new Check(label, "count", 0, actual, actual);
    }

    record Totals(long expected, long actual, long discrepancies) {}
    record Check(String label, String unit, long expected, long actual, long discrepancies) {}
    record Snapshot(String state, OffsetDateTime checkedAt, List<Check> checks) {}
}
