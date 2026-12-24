package com.cupk.testing;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.SpringApplication;
import org.springframework.context.support.GenericApplicationContext;
import org.springframework.core.env.StandardEnvironment;
import org.springframework.core.env.SystemEnvironmentPropertySource;
import org.springframework.mock.env.MockEnvironment;

import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.jupiter.api.Assertions.*;

class TestDatabaseIsolationTest {
    private final AtomicBoolean beanCreated = new AtomicBoolean();

    @ParameterizedTest
    @CsvSource({
            "url,''",
            "url,jdbc:mysql://db.invalid/development",
            "url,jdbc:h2:file:./data/contest-demo/academy",
            "url,jdbc:h2:tcp://db.invalid/mem:tests",
            "url,jdbc:h2:mem:probe;INIT=RUNSCRIPT FROM 'ignored'",
            "driver-class-name,com.mysql.cj.jdbc.Driver",
            "jndi-name,java:comp/env/jdbc/demo",
            "type,org.apache.tomcat.jdbc.pool.DataSource",
            "hikari.jdbcUrl,jdbc:h2:file:./recording",
            "hikari.data-source-class-name,org.h2.jdbcx.JdbcDataSource",
            "hikari.data-source-properties.URL,jdbc:mysql://db.invalid/development",
            "hikari.connection-init-sql,SELECT 1",
            "SPRING_DATASOURCE_URL,jdbc:mysql://db.invalid/demo",
            "SPRING_DATASOURCE_HIKARI_JDBCURL,jdbc:h2:file:./demo"
    })
    void stopsBeforeAnySingletonEvenWithLateOverrides(String key, String value) {
        var error = assertThrows(IllegalStateException.class, () -> refresh(key, value));
        assertFalse(beanCreated.get());
        assertTrue(error.getMessage().contains("in-memory H2"));
        if (!value.isEmpty()) assertFalse(error.getMessage().contains(value));
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "jdbc:h2:mem:academy-tests;MODE=MySQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1",
            "jdbc:h2:mem:assistant-integration;MODE=MySQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1",
            "jdbc:h2:mem:isolated_1"
    })
    void permitsSeparateNamedTestStores(String url) {
        refresh("url", url);
        assertTrue(beanCreated.get());
    }

    // Use only a fake singleton and a mock environment, never JDBC or application auto-configuration.
    private void refresh(String key, String value) {
        var env = new MockEnvironment()
                .withProperty("spring.datasource.driver-class-name", "org.h2.Driver")
                .withProperty("spring.datasource.url", "jdbc:h2:mem:initial");
        try (var context = new GenericApplicationContext()) {
            context.setEnvironment(env);
            new SpringApplication().getInitializers().stream()
                    .filter(TestDatabaseIsolation.class::isInstance)
                    .map(TestDatabaseIsolation.class::cast)
                    .forEach(initializer -> initializer.initialize(context));
            if (key.startsWith("SPRING_")) {
                env.getPropertySources().addFirst(new SystemEnvironmentPropertySource(
                        StandardEnvironment.SYSTEM_ENVIRONMENT_PROPERTY_SOURCE_NAME, Map.of(key, value)));
            } else {
                env.setProperty("spring.datasource." + key, value);
            }
            context.registerBean(Object.class, () -> {
                beanCreated.set(true);
                return new Object();
            });
            context.refresh();
        }
    }
}
