package com.cupk.testing;

import org.springframework.boot.context.properties.bind.Bindable;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.context.ApplicationContextInitializer;
import org.springframework.context.ConfigurableApplicationContext;

import java.util.regex.Pattern;

/** Test classpath only. No driver or connection is needed to validate the effective configuration. */
public final class TestDatabaseIsolation implements ApplicationContextInitializer<ConfigurableApplicationContext> {
    private static final Pattern TEST_URL = Pattern.compile(
            "jdbc:h2:mem:[a-zA-Z0-9_-]+(?:;(?:MODE=MySQL|DATABASE_TO_LOWER=TRUE|DB_CLOSE_DELAY=-1))*");

    @Override
    public void initialize(ConfigurableApplicationContext context) {
        // Wait for test property sources and context customizers, but precede DataSource and schema creation.
        context.addBeanFactoryPostProcessor(factory -> {
            var config = Binder.get(context.getEnvironment());
            String url = config.bind("spring.datasource.url", String.class).orElse("");
            String driver = config.bind("spring.datasource.driver-class-name", String.class).orElse("");
            // A pool-specific JDBC URL, JNDI or custom DataSource could supersede the validated URL.
            if (!TEST_URL.matcher(url).matches() || !"org.h2.Driver".equals(driver)
                    || config.bind("spring.datasource.jndi-name", String.class).isBound()
                    || config.bind("spring.datasource.type", String.class).isBound()
                    || config.bind("spring.datasource.hikari", Bindable.mapOf(String.class, String.class)).isBound()) {
                throw new IllegalStateException("Tests require a named in-memory H2 database with test-only "
                        + "options and no JNDI, custom datasource or Hikari overrides.");
            }
        });
    }
}
