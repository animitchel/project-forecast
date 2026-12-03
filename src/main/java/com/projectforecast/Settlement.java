package com.projectforecast;

import java.time.Clock;
import java.time.OffsetDateTime;
import java.util.List;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Service
public class Settlement {
    private final JdbcClient db;
    private final CreditLedger ledger;
    private final Clock clock;

    Settlement(JdbcClient db, CreditLedger ledger, Clock clock) {
        this.db = db;
        this.ledger = ledger;
        this.clock = clock;
    }

    // Called in the final approval transaction, which already owns the market lock.
    @Transactional(propagation = Propagation.MANDATORY)
    public void plan(String market, int version, String outcome, OffsetDateTime now) {
        long collateral = collateral(market);
        var policy = db.sql("select winning_payout, void_payout from resolution_terms where market_id = :market")
                .param("market", market).query(PayoutPolicy.class).single();
        boolean backed = db.sql("""
                select
                    coalesce(sum(available) filter (where outcome = 'YES'), 0) * :winning = :collateral
                    and coalesce(sum(available) filter (where outcome = 'NO'), 0) * :winning = :collateral
                    and coalesce(sum(reserved), 0) = 0
                    and not exists (select 1 from trade_order where market_id = :market and status = 'OPEN')
                from position where market_id = :market
                """).param("market", market).param("collateral", collateral).param("winning", policy.winningPayout())
                .query(Boolean.class).single()
                && collateralMatchesJournal(market, collateral);
        db.sql("""
                insert into settlement_batch(market_id, version, status, collateral, failure, started_at)
                values (:market, :version, :status, :collateral, :failure, :now)
                """).param("market", market).param("version", version).param("status", backed ? "PROCESSING" : "FAILED")
                .param("failure", backed ? null : "Positions, open reserves or collateral do not reconcile")
                .param("now", now).param("collateral", collateral).update();
        if (backed) {
            db.sql("""
                    insert into settlement_item(market_id, trader_id, outcome, quantity, payout)
                    select market_id, trader_id, outcome, available,
                        available * case when :outcome = 'VOID' then :void when outcome = :outcome then :winning else 0 end
                    from position where market_id = :market and available > 0
                    order by trader_id, outcome
                    """).param("market", market).param("outcome", outcome).param("void", policy.voidPayout())
                    .param("winning", policy.winningPayout()).update();
        }
    }

    public List<String> pendingMarkets() {
        return db.sql("select market_id from settlement_batch where status = 'PROCESSING' order by market_id")
                .query(String.class).list();
    }

    @Transactional
    public boolean process(String market, int limit) {
        if (limit < 1 || limit > 1000) {
            throw new IllegalArgumentException("Invalid settlement batch size");
        }
        if (!db.sql("select closed from market where id = :market for update").param("market", market)
                .query(Boolean.class).optional().orElse(false)) {
            return false;
        }
        var original = db.sql("select collateral from settlement_batch where market_id = :market and status = 'PROCESSING'")
                .param("market", market).query(Long.class).optional();
        if (original.isEmpty()) {
            return false;
        }
        if (!reconciles(market, original.orElseThrow())) {
            db.sql("""
                    update settlement_batch set status = 'FAILED', failure = 'Payout plan, journal or remaining assets do not reconcile'
                    where market_id = :market
                    """).param("market", market).update();
            return false;
        }
        var items = db.sql("""
                select i.id, i.trader_id, i.outcome, i.quantity, i.payout from settlement_item i
                where i.market_id = :market and not exists (
                    select 1 from settlement_redemption r where r.item_id = i.id)
                order by i.id limit :limit
                """).param("market", market).param("limit", limit).query(Item.class).list();
        if (!items.isEmpty()) {
            var actors = items.stream().map(Item::traderId).distinct().toList();
            db.sql("select id from trader where id in (:actors) order by id for update")
                    .param("actors", actors).query(String.class).list();
            for (Item item : items) {
                redeem(market, item);
            }
        }
        boolean done = !db.sql("""
                select exists (select 1 from settlement_item i where i.market_id = :market and not exists
                    (select 1 from settlement_redemption r where r.item_id = i.id))
                """).param("market", market).query(Boolean.class).single();
        if (done) {
            if (!reconciles(market, original.orElseThrow())) {
                throw new IllegalStateException("Final payout verification failed; batch transaction rolled back");
            }
            db.sql("update settlement_batch set status = 'SETTLED', finished_at = :now where market_id = :market")
                    .param("now", OffsetDateTime.now(clock)).param("market", market).update();
        }
        return done;
    }

    private boolean reconciles(String market, long original) {
        long remaining = collateral(market);
        if (!collateralMatchesJournal(market, remaining)) {
            return false;
        }
        return db.sql("""
                with planned as (
                    select i.*, r.item_id is not null as redeemed, j.id as journal_id,
                        j.amount as posted, j.debit_account, j.credit_account
                    from settlement_item i
                    left join settlement_redemption r on r.item_id = i.id
                    left join credit_journal j on j.settlement_item_id = i.id
                    where i.market_id = :market
                )
                select coalesce((select sum(payout) from planned), 0) = :original
                    and coalesce((select sum(payout) from planned where not redeemed), 0) = :remaining
                    and not exists (
                        select 1 from position p left join planned i using (market_id, trader_id, outcome)
                        where p.market_id = :market and
                          (p.reserved <> 0 or p.available <> case when i.redeemed then 0 else coalesce(i.quantity, 0) end))
                    and not exists (select 1 from planned where
                        case when redeemed and payout > 0 then
                            posted is distinct from payout or debit_account is distinct from 'collateral/' || :market
                              or credit_account is distinct from 'available/' || trader_id
                        else journal_id is not null end)
                """).param("market", market).param("original", original).param("remaining", remaining)
                .query(Boolean.class).single();
    }

    private boolean collateralMatchesJournal(String market, long balance) {
        return db.sql("""
                select coalesce((select sum(amount) from credit_journal where credit_account = :id), 0)
                    - coalesce((select sum(amount) from credit_journal where debit_account = :id), 0) = :balance
                """).param("id", CreditLedger.collateral(market)).param("balance", balance).query(Boolean.class).single();
    }

    private void redeem(String market, Item item) {
        ledger.redeem(item.id(), market, item.traderId(), item.payout());
        int consumed = db.sql("""
                update position set available = 0
                where market_id = :market and trader_id = :trader and outcome = :outcome
                    and available = :quantity and reserved = 0
                """).param("market", market).param("trader", item.traderId()).param("outcome", item.outcome())
                .param("quantity", item.quantity()).update();
        if (consumed != 1) {
            throw new IllegalStateException("Settlement position changed; batch transaction rolled back");
        }
        db.sql("insert into settlement_redemption(item_id, redeemed_at) values (:id, :now)")
                .param("id", item.id()).param("now", OffsetDateTime.now(clock)).update();
    }

    private long collateral(String market) {
        return db.sql("select balance from credit_account where id = :id")
                .param("id", CreditLedger.collateral(market)).query(Long.class).single();
    }

    private record Item(long id, String traderId, String outcome, long quantity, long payout) {}
    private record PayoutPolicy(int winningPayout, int voidPayout) {}
}
