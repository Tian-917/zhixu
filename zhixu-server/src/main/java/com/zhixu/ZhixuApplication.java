package com.zhixu;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

@SpringBootApplication
public class ZhixuApplication {
    public static void main(String[] args) {
        if (args.length == 3 && "--parse-upload".equals(args[0])) {
            com.zhixu.file.DocumentParser.run(args[1], java.nio.file.Path.of(args[2]));
            return;
        }
        if (args.length == 3 && "--check-upload".equals(args[0])) {
            System.exit(com.zhixu.file.DocumentCheck.exitCode(args[1], java.nio.file.Path.of(args[2])));
            return;
        }
        if (java.util.Arrays.stream(args).anyMatch(arg -> arg.startsWith("--replay-deletions"))) {
            if (args.length != 3 || !"--replay-deletions".equals(args[0]) || !args[2].matches("[0-9]+")) {
                throw new IllegalArgumentException("Expected --replay-deletions FILE ROWS");
            }
            var app = new SpringApplication(ZhixuApplication.class);
            app.setWebApplicationType(org.springframework.boot.WebApplicationType.NONE);
            try (var context = app.run()) {
                context.getBean(com.zhixu.privacy.DeletionReplay.class)
                        .replay(java.nio.file.Path.of(args[1]), Long.parseLong(args[2]));
            } catch (Exception failure) {
                com.zhixu.common.SafeLog.unexpected(failure);
                System.exit(1);
            }
            return;
        }
        SpringApplication.run(ZhixuApplication.class, args);
    }
}
