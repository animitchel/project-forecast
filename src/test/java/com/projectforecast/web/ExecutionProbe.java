package com.projectforecast.web;

import java.time.Clock;
import java.util.Arrays;
import java.util.Locale;

import org.springframework.context.ApplicationContext;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import com.projectforecast.TradeCommand.Side;
import static com.projectforecast.TradeCommand.Outcome.YES;
import static com.projectforecast.TradeCommand.Side.BUY;
import static org.assertj.core.api.Assertions.assertThat;

/** Exercise the actual report without HTTP or staff credentials. */
public final class ExecutionProbe {
    private final ExecutionQuality report;
    private final TransactionTemplate read;

    public ExecutionProbe(ApplicationContext context, Clock clock) {
        report = new ExecutionQuality(context.getBean(JdbcClient.class), context.getBean(JdbcTemplate.class), clock);
        read = new TransactionTemplate(context.getBean(PlatformTransactionManager.class));
        read.setReadOnly(true);
        read.setIsolationLevel(TransactionDefinition.ISOLATION_REPEATABLE_READ);
        read.setTimeout(10);
    }

    public String measure(String market, int orders) {
        long[] buys = new long[8], sells = new long[8];
        for (int i = 0; i < buys.length; i++) {
            for (Side side : Side.values()) {
                long start = System.nanoTime();
                var result = read.execute(status -> report.inspect(market, YES, side, side == BUY ? 44 : 42, 5));
                (side == BUY ? buys : sells)[i] = System.nanoTime() - start;
                verify(result, side, orders / 5);
            }
        }
        return "EXECUTION orders=" + orders + " markets=1 repeats=7 buy_ms=" + summary(buys)
                + " sell_ms=" + summary(sells);
    }

    private static void verify(ExecutionQuality.Report result, Side side, long cycles) {
        var q = result.quality();
        assertThat(result.quote().available()).isZero();
        assertThat(q.orders()).isEqualTo((side == BUY ? 2 : 3) * cycles);
        assertThat(q.requested()).isEqualTo(10 * cycles);
        assertThat(q.immediateShares()).isEqualTo(5 * cycles);
        assertThat(q.immediateFull()).isEqualTo(cycles);
        assertThat(q.immediatePartial()).isZero();
        assertThat(q.completed()).isEqualTo(q.orders());
        assertThat(q.cancelled()).isZero();
        assertThat(q.expectedPrice()).isEqualByComparingTo("42");
        assertThat(q.actualPrice()).isEqualByComparingTo("42");
        assertThat(q.slippage()).isEqualByComparingTo(side == BUY ? "3" : "0");
        assertThat(q.multiPriceOrders()).isEqualTo(side == BUY ? cycles : 0);
        assertThat(result.gaps()).isEqualTo(new ExecutionQuality.Gaps(cycles, cycles - 1, cycles - 1, 4000L));
    }

    private static String summary(long[] times) {
        Arrays.sort(times, 1, times.length);
        return String.format(Locale.ROOT, "%.3f/%.3f/%.3f", times[0] / 1e6, times[4] / 1e6, times[7] / 1e6);
    }
}
