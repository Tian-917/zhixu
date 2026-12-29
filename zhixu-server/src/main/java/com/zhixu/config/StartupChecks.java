package com.zhixu.config;

import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

import org.springframework.context.ApplicationContextInitializer;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.core.env.Environment;
import org.springframework.util.StringUtils;

import com.zhixu.common.SafeLog;

/** Run before DataSource construction and Flyway, including in a packaged JAR. */
public final class StartupChecks implements ApplicationContextInitializer<ConfigurableApplicationContext> {
    @Override
    public void initialize(ConfigurableApplicationContext context) {
        var env = context.getEnvironment();
        check(env, System.getenv());
        if (env.matchesProfiles("test") && !context.getBeanFactory().containsSingleton("dataSource")) {
            throw SafeLog.configurationError("Isolated test environment required");
        }
    }

    static void check(Environment env, Map<String, String> secrets) {
        String[] profiles = env.getActiveProfiles();
        if (profiles.length == 0) {
            profiles = env.getDefaultProfiles();
        }
        if (profiles.length != 1 || !List.of("dev", "prod", "test").contains(profiles[0])) {
            throw SafeLog.configurationError("Select exactly one profile: dev, test, prod");
        }
        if ("test".equals(profiles[0])) {
            return;
        }
        var keys = "dev".equals(profiles[0]) ? Stream.of("ZHIXU_DB_PASSWORD")
                : Stream.of("ZHIXU_DB_URL", "ZHIXU_DB_USER", "ZHIXU_DB_PASSWORD");
        var missing = keys.filter(key -> !StringUtils.hasText(env.getProperty(key)));
        if ("prod".equals(profiles[0])) {
            missing = Stream.concat(missing, Stream.of("ZHIXU_WECHAT_APP_ID", "ZHIXU_WECHAT_APP_SECRET")
                    .filter(key -> !StringUtils.hasText(secrets.get(key))));
        }
        var names = missing.toList();
        if (!names.isEmpty()) {
            throw SafeLog.configurationError("Missing configuration: " + String.join(", ", names));
        }
    }
}
