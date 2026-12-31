package com.projectforecast.web;

import java.math.BigInteger;
import java.time.Clock;
import java.time.OffsetDateTime;
import java.util.HashMap;
import java.util.UUID;

import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Profile("local-web")
class ExposureMonitor {
    private final JdbcClient db;
    private final Clock clock;

    ExposureMonitor(JdbcClient db, Clock clock) {
        this.db = db;
        this.clock = clock;
    }

    record Settings(String actor, int marketPercent, int categoryPercent, int totalShares) {}
    private record Holding(String marketId, String question, String category, BigInteger amount) {}
    private record Open(UUID id, String scope, String subject, int threshold) {}
    private record Key(String scope, String subject) {}
    private record Measure(String label, BigInteger amount) {}

    @Scheduled(fixedDelayString = "PT4S", initialDelayString = "${forecast.notification-start:PT4S}")
    @Transactional
    public void sample() {
        db.sql("""
                select l.trader_id as actor, l.market_percent, l.category_percent, l.total_shares
                from exposure_limits l join trader t on t.id=l.trader_id and t.eligible
                join web_account a on a.trader_id=t.id and a.role='TRADER'
                where l.market_percent>0 or l.category_percent>0 or l.total_shares>0
                order by l.trader_id for update of l skip locked
                """).query(Settings.class).list().forEach(this::check);
    }

    // Both callers hold the trader's exposure_limits row lock through the entire check.
    void check(Settings settings) {
        var actor = settings.actor();
        var holdings = db.sql("""
                select m.id as market_id, m.question, m.category,
                    abs(sum((case p.outcome when 'YES' then 1 else -1 end) *
                        (p.available::numeric + p.reserved))) as amount
                from position p join market m on m.id=p.market_id and not m.pilot_only
                where p.trader_id=:actor and (p.available>0 or p.reserved>0)
                group by m.id, m.question, m.category
                """).param("actor", actor).query(Holding.class).list();
        var measures = new HashMap<Key, Measure>();
        var total = BigInteger.ZERO;
        for (var m : holdings) {
            total = total.add(m.amount());
            measures.put(new Key("MARKET", m.marketId()), new Measure(m.question(), m.amount()));
            measures.merge(new Key("CATEGORY", m.category()), new Measure(m.category(), m.amount()),
                    (a, b) -> new Measure(a.label(), a.amount().add(b.amount())));
        }
        measures.put(new Key("TOTAL", ""), new Measure("Directional shares", total));
        var now = OffsetDateTime.now(clock);
        var open = db.sql("""
                select id, scope, subject, threshold from exposure_breach
                where trader_id=:actor and ended_at is null
                """).param("actor", actor).query(Open.class).list();
        for (var item : open) {
            var key = new Key(item.scope(), item.subject());
            int limit = threshold(settings, key);
            var amount = measures.getOrDefault(key, new Measure("", BigInteger.ZERO)).amount();
            if (limit == item.threshold() && reached(key, amount, total, limit)) {
                measures.remove(key);
                continue;
            }
            String reason = limit == 0 ? "DISABLED" : limit != item.threshold() ? "CHANGED" : "RECOVERED";
            db.sql("""
                    update exposure_breach set ended_at=:now, reason=:reason, end_amount=:amount, end_total=:total
                    where id=:id and trader_id=:actor and ended_at is null
                    """).param("now", now).param("reason", reason).param("amount", new java.math.BigDecimal(amount))
                    .param("total", new java.math.BigDecimal(total)).param("id", item.id()).param("actor", actor).update();
        }
        for (var entry : measures.entrySet()) {
            var key = entry.getKey();
            var value = entry.getValue();
            int limit = threshold(settings, key);
            if (!reached(key, value.amount(), total, limit)) continue;
            db.sql("""
                    insert into exposure_breach(id,trader_id,scope,subject,label,threshold,amount,total,detected_at)
                    values (:id,:actor,:scope,:subject,:label,:limit,:amount,:total,:now)
                    """).param("id", UUID.randomUUID()).param("actor", actor).param("scope", key.scope())
                    .param("subject", key.subject()).param("label", value.label()).param("limit", limit)
                    .param("amount", new java.math.BigDecimal(value.amount()))
                    .param("total", new java.math.BigDecimal(total)).param("now", now).update();
        }
    }

    private static int threshold(Settings settings, Key key) {
        return switch (key.scope()) {
            case "MARKET" -> settings.marketPercent();
            case "CATEGORY" -> settings.categoryPercent();
            default -> settings.totalShares();
        };
    }

    private static boolean reached(Key key, BigInteger amount, BigInteger total, int limit) {
        if (limit == 0 || total.signum() == 0) return false;
        var value = BigInteger.valueOf(limit);
        return key.scope().equals("TOTAL") ? amount.compareTo(value) >= 0
                : amount.multiply(BigInteger.valueOf(100)).compareTo(total.multiply(value)) >= 0;
    }
}
