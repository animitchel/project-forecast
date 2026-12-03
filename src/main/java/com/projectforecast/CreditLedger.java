package com.projectforecast;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import static com.projectforecast.TradeCommand.require;

@Component
@Transactional(propagation = Propagation.MANDATORY)
public class CreditLedger {
    private final JdbcClient db;

    CreditLedger(JdbcClient db) {
        this.db = db;
    }

    void transfer(String market, long sequence, String from, String to, long amount, String reason) {
        if (amount == 0) {
            return;
        }
        moveBalance(from, to, amount);
        db.sql("""
                insert into credit_journal(debit_account, credit_account, amount, market_id, command_sequence, reason)
                values (:from, :to, :amount, :market, :sequence, :reason)
                """).param("from", from).param("to", to).param("amount", amount).param("market", market)
                .param("sequence", sequence).param("reason", reason).update();
    }

    void redeem(long item, String market, String trader, long amount) {
        if (amount == 0) {
            return;
        }
        String from = collateral(market);
        String to = available(trader);
        moveBalance(from, to, amount);
        db.sql("""
                insert into credit_journal(debit_account, credit_account, amount, settlement_item_id, reason)
                values (:from, :to, :amount, :item, 'SETTLEMENT')
                """).param("from", from).param("to", to).param("amount", amount).param("item", item).update();
    }

    public void grantPilotCredits(String trader) {
        String account = available(trader);
        if (db.sql("update credit_account set balance = balance - 1000 where id = 'issuance'").update() != 1
                || db.sql("update credit_account set balance = balance + 1000 where id = :account")
                .param("account", account).update() != 1) {
            throw new IllegalStateException("Pilot grant accounts are unavailable");
        }
        db.sql("""
                insert into credit_journal(debit_account, credit_account, amount, reason, pilot_trader_id)
                values ('issuance', :account, 1000, 'PILOT_GRANT', :trader)
                """).param("account", account).param("trader", trader).update();
    }

    private void moveBalance(String from, String to, long amount) {
        require(amount > 0 && !from.equals(to), "Invalid credit posting");
        int debited = db.sql("""
                update credit_account set balance = balance - :amount
                where id = :id and balance >= :amount
                """).param("amount", amount).param("id", from).update();
        require(debited == 1, "Insufficient credits in " + from);
        int credited = db.sql("update credit_account set balance = balance + :amount where id = :id")
                .param("amount", amount).param("id", to).update();
        if (credited != 1) {
            throw new IllegalStateException("Credit account is missing: " + to);
        }
    }

    static String available(String actor) {
        return "available/" + actor;
    }

    static String reserved(String actor) {
        return "reserved/" + actor;
    }

    static String collateral(String market) {
        return "collateral/" + market;
    }
}
