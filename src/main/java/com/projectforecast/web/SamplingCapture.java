package com.projectforecast.web;

import java.sql.SQLException;
import java.time.Clock;
import java.time.Instant;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;
import org.springframework.jdbc.CannotGetJdbcConnectionException;

final class SamplingCapture {
    enum Failure { LOCK_TIMEOUT, SERIALIZATION, UNAVAILABLE, QUERY_TIMEOUT, UNEXPECTED, INTERRUPTED, EXPIRED }

    record Result(Instant scheduledAt, Instant startedAt, Instant observedAt, long durationMs,
                  Integer expected, int written, int retries, Failure failure, boolean committed) {}

    static Failure classify(RuntimeException failure) {
        for (Throwable cause = failure; cause != null; cause = cause.getCause()) {
            if (cause instanceof CannotGetJdbcConnectionException) return Failure.UNAVAILABLE;
            if (cause instanceof SQLException sql && sql.getSQLState() != null) {
                String state = sql.getSQLState();
                if (state.startsWith("08")) return Failure.UNAVAILABLE;
                return switch (state) {
                    case "55P03" -> Failure.LOCK_TIMEOUT;
                    case "40001" -> Failure.SERIALIZATION;
                    case "57014" -> Failure.QUERY_TIMEOUT;
                    default -> Failure.UNEXPECTED;
                };
            }
        }
        return Failure.UNEXPECTED;
    }

    interface Writer {
        int persist(MarketLiquidity.Snapshot snapshot, Runnable beforeCommit);
    }

    private static final class Expired extends RuntimeException {}

    private static long bucket(Instant time) {
        return Math.floorDiv(time.getEpochSecond(), LiquidityHistory.SECONDS);
    }

    static Result run(Clock clock, Instant scheduled, boolean retry, Supplier<MarketLiquidity.Snapshot> read,
                      Writer write) {
        Instant started = clock.instant();
        long begin = System.nanoTime();
        Failure failure = null;
        int retries = 0;
        MarketLiquidity.Snapshot snapshot = null;
        int written = 0;
        boolean committed = false;
        Runnable guard = () -> {
            Instant now = clock.instant();
            if (bucket(now) != bucket(started) || !now.isBefore(scheduled.plusSeconds(LiquidityHistory.SECONDS))
                    || System.nanoTime() - begin >= TimeUnit.SECONDS.toNanos(2)
                    || Thread.currentThread().isInterrupted()) throw new Expired();
        };
        while (true) {
            if (Thread.currentThread().isInterrupted()) {
                failure = Failure.INTERRUPTED;
                break;
            }
            if (!started.isBefore(scheduled.plusSeconds(LiquidityHistory.SECONDS))) {
                failure = Failure.EXPIRED;
                break;
            }
            try {
                if (failure != null) {
                    guard.run();
                    retries++;
                }
                snapshot = null;
                snapshot = read.get();
                if (retries > 0) guard.run();
                written = write.persist(snapshot, retries > 0 ? guard : () -> {});
                committed = true;
                break;
            } catch (Expired expired) {
                // Preserve the initiating SQL category. The retry is rolled back if the budget elapsed.
                if (Thread.currentThread().isInterrupted()) failure = Failure.INTERRUPTED;
                break;
            } catch (RuntimeException ex) {
                failure = classify(ex);
                if (!retry || retries == 2 || (failure != Failure.LOCK_TIMEOUT && failure != Failure.SERIALIZATION)) break;
                try {
                    Thread.sleep(50L << retries);
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                    failure = Failure.INTERRUPTED;
                    break;
                }
            }
        }
        return new Result(scheduled, started, snapshot == null ? null : snapshot.observedAt().toInstant(),
                TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - begin),
                snapshot == null ? null : snapshot.markets().size() * 2, written, retries, failure, committed);
    }
}
