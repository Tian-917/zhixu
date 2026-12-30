package com.zhixu;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

@SpringBootApplication
public class ZhixuApplication {
    public static void main(String[] args) {
        if (args.length == 3 && "--check-upload".equals(args[0])) {
            System.exit(com.zhixu.file.DocumentCheck.exitCode(args[1], java.nio.file.Path.of(args[2])));
            return;
        }
        SpringApplication.run(ZhixuApplication.class, args);
    }
}
