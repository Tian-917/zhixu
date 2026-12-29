package com.zhixu.config;

import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;

import static org.junit.jupiter.api.Assertions.*;

class StartupChecksTest {
    @Test
    void listsOnlyMissingNamesAndRejectsMixedProfiles() {
        var env = new MockEnvironment();
        env.setActiveProfiles("prod");
        assertEquals("Missing configuration: ZHIXU_DB_URL, ZHIXU_DB_USER, ZHIXU_DB_PASSWORD",
                assertThrows(IllegalStateException.class, () -> StartupChecks.check(env)).getMessage());
        env.withProperty("ZHIXU_DB_USER", " ").withProperty("ZHIXU_DB_PASSWORD", "secret-marker");
        assertEquals("Missing configuration: ZHIXU_DB_URL, ZHIXU_DB_USER",
                assertThrows(IllegalStateException.class, () -> StartupChecks.check(env)).getMessage());
        env.withProperty("ZHIXU_DB_USER", "user").withProperty("ZHIXU_DB_URL", "jdbc:mysql://example.invalid/db");
        assertDoesNotThrow(() -> StartupChecks.check(env));
        env.setActiveProfiles("prod", "dev");
        assertThrows(IllegalStateException.class, () -> StartupChecks.check(env));
    }
}
