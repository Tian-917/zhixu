package com.zhixu;

import org.junit.jupiter.api.Test;
import org.springframework.context.support.GenericApplicationContext;
import org.springframework.mock.env.MockEnvironment;

import static org.junit.jupiter.api.Assertions.*;

class IsolatedDatabaseTest {
    @Test
    void fixesTheAccountHostAndSchemaWithoutOpeningAConnection() {
        var env = new MockEnvironment().withProperty("ZHIXU_DB_URL", "jdbc:mysql://example.invalid/zhixu")
                .withProperty("ZHIXU_DB_USER", "root").withProperty("ZHIXU_DB_PASSWORD", "prod-marker")
                .withProperty("ZHIXU_SMOKE_DB_USER", "root");
        assertThrows(IllegalStateException.class, () -> IsolatedDatabase.isolatedDataSource(env));
        env.withProperty("ZHIXU_SMOKE_DB_PASSWORD", "test-marker");
        var source = IsolatedDatabase.isolatedDataSource(env);
        assertTrue(source.getUrl().startsWith("jdbc:mysql://127.0.0.1:13306/zhixu_smoke?"));
        assertEquals("zhixu_smoke", source.getUsername());
        assertEquals("test-marker", source.getPassword());
        for (String port : new String[] {"", "0", "65536", "3306/zhixu?", "3306,other:3306"}) {
            env.withProperty("ZHIXU_DB_PORT", port);
            assertThrows(IllegalStateException.class, () -> IsolatedDatabase.isolatedDataSource(env));
        }
    }

    @Test
    void rejectsOverridesBeforeStartup() {
        for (String key : new String[] {"spring.flyway.url", "spring.flyway.user", "spring.datasource.url",
                "spring.datasource.hikari.jdbc-url", "spring.datasource.jndi-name"}) {
            var env = new MockEnvironment().withProperty("ZHIXU_SMOKE_DB_PASSWORD", "test-marker")
                    .withProperty(key, "external-marker");
            var error = assertThrows(IllegalStateException.class, () -> IsolatedDatabase.isolatedDataSource(env));
            assertFalse(error.getMessage().contains("external-marker"));
        }
        try (var context = new GenericApplicationContext()) {
            context.getEnvironment().setActiveProfiles("prod");
            assertThrows(IllegalStateException.class, () -> new IsolatedDatabase().initialize(context));
        }
    }
}
