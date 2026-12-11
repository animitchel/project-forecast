package com.projectforecast;

import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

/** Stop all application workers and the pool before dropping the test-owned schema. */
public final class IsolatedSchemas {
    private IsolatedSchemas() {}

    public static void close(ConfigurableApplicationContext context, String schema) {
        if (!schema.matches("(?:resolution_|pilot_test_|test_)[0-9a-f]{32}")) {
            throw new IllegalArgumentException("Not an isolated test schema");
        }
        var env = context.getEnvironment();
        var cleanup = new DriverManagerDataSource(env.getRequiredProperty("spring.datasource.url"),
                env.getRequiredProperty("spring.datasource.username"), env.getProperty("spring.datasource.password", ""));
        context.close();
        JdbcClient.create(cleanup).sql("drop schema " + schema + " cascade").update();
    }
}
