package com.projectforecast;

import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

/** Use migration credentials only for deliberately privileged test fixture operations. */
public final class IsolatedSchemas {
    private IsolatedSchemas() {}

    public static JdbcClient owner(ConfigurableApplicationContext context, String schema) {
        if (!schema.matches("(?:resolution_|pilot_test_|test_)[0-9a-f]{32}")) {
            throw new IllegalArgumentException("Not an isolated test schema");
        }
        var env = context.getEnvironment();
        var dataSource = new DriverManagerDataSource(env.getRequiredProperty("spring.flyway.url"),
                env.getRequiredProperty("spring.flyway.user"), env.getRequiredProperty("spring.flyway.password"));
        dataSource.setSchema(schema);
        return JdbcClient.create(dataSource);
    }

    public static void close(ConfigurableApplicationContext context, String schema) {
        var owner = owner(context, schema);
        context.close();
        owner.sql("drop schema " + schema + " cascade").update();
    }
}
