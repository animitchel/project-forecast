package com.projectforecast;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.function.Supplier;
import javax.sql.DataSource;
import org.springframework.beans.factory.config.BeanPostProcessor;
import org.springframework.jdbc.datasource.DelegatingDataSource;

import static org.assertj.core.api.Assertions.assertThat;

/** Only attached to the measured schema. Ignore setup, replay, the injector and the duplicate probe. */
public final class SamplingTimings implements BeanPostProcessor {
    private final ConcurrentHashMap<String, ConcurrentLinkedQueue<Long>> samples = new ConcurrentHashMap<>();
    private final ThreadLocal<Span> current = new ThreadLocal<>();

    private static final class Span {
        final String role;
        final long start = System.nanoTime();
        long checkout, locked, first, last;
        Span(String role) { this.role = role; }
    }

    private void add(String name, long nanos) {
        samples.computeIfAbsent(name, ignored -> new ConcurrentLinkedQueue<>()).add(nanos);
    }

    public <T> T time(String role, Supplier<T> operation) {
        var span = new Span(role);
        current.set(span);
        try {
            return operation.get();
        } finally {
            long end = System.nanoTime();
            current.remove();
            add(role, end - span.start);
            if (span.first != 0) add("afterFirst", end - span.first);
            if (span.last != 0) add("afterLast", end - span.last);
        }
    }

    @Override
    public Object postProcessAfterInitialization(Object bean, String name) {
        if (!(bean instanceof DataSource source) || !name.equals("dataSource")) return bean;
        return new DelegatingDataSource(source) {
            @Override
            public Connection getConnection() throws SQLException {
                var span = current.get();
                long start = System.nanoTime();
                var connection = super.getConnection();
                if (span == null) return connection;
                span.checkout = System.nanoTime();
                add(span.role + "Pool", span.checkout - start);
                return (Connection) Proxy.newProxyInstance(getClass().getClassLoader(),
                        new Class<?>[]{Connection.class}, (proxy, method, args) -> {
                    String call = method.getName();
                    if (call.equals("commit") || call.equals("rollback")) {
                        long begin = System.nanoTime();
                        if (span.locked != 0) add("processing", begin - span.locked);
                        try {
                            return invoke(connection, method, args);
                        } finally {
                            add(span.role + call, System.nanoTime() - begin);
                        }
                    }
                    Object result = invoke(connection, method, args);
                    if (call.equals("prepareStatement")) {
                        String sql = (String) args[0];
                        if (sql.contains("insert into liquidity_sample")) return timed(result, span, false);
                        if (sql.contains("select closes_at, closed, sequence, pilot_only from market")
                                && sql.contains("for update")) return timed(result, span, true);
                    }
                    return result;
                });
            }
        };
    }

    private Object timed(Object statement, Span span, boolean market) {
        return Proxy.newProxyInstance(getClass().getClassLoader(), new Class<?>[]{PreparedStatement.class},
                (proxy, method, args) -> {
            if (!method.getName().startsWith("execute")) return invoke(statement, method, args);
            long start = System.nanoTime();
            boolean success = false;
            try {
                Object result = invoke(statement, method, args);
                success = true;
                return result;
            } finally {
                long end = System.nanoTime();
                if (market) {
                    span.locked = end;
                    add("prepare", start - span.checkout);
                    add("market", end - start);
                } else {
                    add(success ? "statement" : "failedStatement", end - start);
                    if (success && span.first == 0) {
                        span.first = end;
                        add("firstWrite", end - span.start);
                    }
                    if (success) span.last = end;
                }
            }
        });
    }

    private static Object invoke(Object target, Method method, Object[] args) throws Throwable {
        try {
            return method.invoke(target, args);
        } catch (InvocationTargetException e) {
            throw e.getCause();
        }
    }

    void verifyOrders(int orders) {
        for (String stage : List.of("order", "orderPool", "prepare", "market", "processing", "ordercommit")) {
            assertThat(samples.get(stage)).as(stage).hasSize(orders);
        }
    }

    void verifyWrites(int commits, int rollbacks) {
        assertThat(samples.get("writePool")).hasSize(commits + rollbacks);
        assertThat(samples.get("writecommit")).hasSize(commits);
        assertThat(samples.get("writerollback")).hasSize(rollbacks);
        assertThat(samples.get("statement")).isNotEmpty();
    }

    void report(String key, int orders) {
        verifyOrders(orders);
        samples.forEach((stage, values) -> {
            var stats = new LiquidityBenchmarkTest.Samples();
            stats.times.addAll(values);
            System.out.printf(Locale.ROOT, "STAGE %s %s %d %s %.3f%n", key, stage, values.size(),
                    stats.summary(), stats.times.getLast() / 1e6);
        });
    }
}
