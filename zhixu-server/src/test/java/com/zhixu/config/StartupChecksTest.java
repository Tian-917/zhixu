package com.zhixu.config;

import java.util.Map;

import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;

import static org.junit.jupiter.api.Assertions.*;

class StartupChecksTest {
    @Test
    void listsOnlyMissingNamesAndRejectsMixedProfiles() {
        var env = new MockEnvironment();
        env.setActiveProfiles("prod");
        var keys = Map.of("ZHIXU_WECHAT_APP_ID", "app", "ZHIXU_WECHAT_APP_SECRET", "private-marker");
        assertEquals("Missing configuration: ZHIXU_DB_URL, ZHIXU_DB_USER, ZHIXU_DB_PASSWORD",
                assertThrows(IllegalStateException.class, () -> StartupChecks.check(env, keys)).getMessage());
        env.withProperty("ZHIXU_DB_USER", " ").withProperty("ZHIXU_DB_PASSWORD", "secret-marker");
        assertEquals("Missing configuration: ZHIXU_DB_URL, ZHIXU_DB_USER",
                assertThrows(IllegalStateException.class, () -> StartupChecks.check(env, keys)).getMessage());
        env.withProperty("ZHIXU_DB_USER", "user").withProperty("ZHIXU_DB_URL", "jdbc:mysql://example.invalid/db");
        env.withProperty("ZHIXU_WECHAT_APP_SECRET", "ignored-marker");
        assertEquals("Missing configuration: ZHIXU_WECHAT_APP_ID, ZHIXU_WECHAT_APP_SECRET",
                assertThrows(IllegalStateException.class, () -> StartupChecks.check(env, Map.of())).getMessage());
        assertDoesNotThrow(() -> StartupChecks.check(env, keys));
        env.setActiveProfiles("prod", "dev");
        assertThrows(IllegalStateException.class, () -> StartupChecks.check(env, keys));
    }
}
