package com.zhixu;

import java.util.Arrays;
import java.util.List;

import org.springframework.context.ApplicationContextInitializer;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.core.Ordered;
import org.springframework.core.env.Environment;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.util.StringUtils;

/** Test classpath only. Fail before Boot can create a pool or Flyway can migrate. */
public final class IsolatedDatabase implements ApplicationContextInitializer<ConfigurableApplicationContext>, Ordered {
    @Override
    public int getOrder() {
        return HIGHEST_PRECEDENCE;
    }

    @Override
    public void initialize(ConfigurableApplicationContext context) {
        var env = context.getEnvironment();
        if (!Arrays.equals(env.getActiveProfiles(), new String[] {"test"})) {
            throw new IllegalStateException("Spring tests require the test profile only");
        }
        context.getBeanFactory().registerSingleton("dataSource", isolatedDataSource(env));
    }

    static DriverManagerDataSource isolatedDataSource(Environment env) {
        for (String key : List.of("spring.flyway.url", "spring.flyway.user", "spring.flyway.password",
                "spring.datasource.url", "spring.datasource.jndi-name", "spring.datasource.hikari.jdbc-url")) {
            if (env.containsProperty(key)) {
                throw new IllegalStateException("Database overrides are disabled in tests: " + key);
            }
        }
        String port = env.getProperty("ZHIXU_DB_PORT", "13306");
        if (!port.matches("[1-9][0-9]{0,4}") || Integer.parseInt(port) > 65535) {
            throw new IllegalStateException("Invalid ZHIXU_DB_PORT");
        }
        String password = env.getProperty("ZHIXU_SMOKE_DB_PASSWORD");
        if (!StringUtils.hasText(password)) {
            throw new IllegalStateException("Missing ZHIXU_SMOKE_DB_PASSWORD");
        }
        return new DriverManagerDataSource("jdbc:mysql://127.0.0.1:" + port + "/zhixu_smoke"
                + "?sslMode=DISABLED&allowPublicKeyRetrieval=true&connectionTimeZone=UTC"
                + "&forceConnectionTimeZoneToSession=true", "zhixu_smoke", password);
    }
}
