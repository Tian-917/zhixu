package com.zhixu.auth;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.context.annotation.Profile;

@TestConfiguration(proxyBeanMethods = false)
@Profile("test")
class WechatStub implements AutoCloseable {
    final String app = "stub-" + UUID.randomUUID();
    private final HttpServer server;
    private final Map<String, String> replies = new ConcurrentHashMap<>();
    private final java.util.concurrent.ExecutorService workers = Executors.newCachedThreadPool();

    volatile Instant now;

    @Bean
    @Primary
    Clock testClock() {
        return new Clock() {
            public ZoneId getZone() { return ZoneOffset.UTC; }
            public Clock withZone(ZoneId zone) { return Clock.fixed(instant(), zone); }
            public Instant instant() { return now == null ? Instant.now() : now; }
        };
    }

    WechatStub() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.setExecutor(workers);
        server.createContext("/sns/jscode2session", this::exchange);
        server.start();
    }

    @Bean
    @Primary
    WechatClient localWechat() {
        return new WechatClient(app, "secret-marker+&", URI.create("http://127.0.0.1:"
                + server.getAddress().getPort() + "/sns/jscode2session"), Duration.ofSeconds(2));
    }

    String code(String openId) {
        return prepare("{\"openid\":\"" + openId + "\",\"session_key\":\"key-marker\"}");
    }

    String prepare(String reply) {
        String code = "code-marker+/=&" + UUID.randomUUID();
        replies.put(code, reply);
        return code;
    }

    private void exchange(HttpExchange exchange) throws IOException {
        try (exchange) {
            var params = new HashMap<String, String>();
            for (String pair : exchange.getRequestURI().getRawQuery().split("&")) {
                String[] parts = pair.split("=", 2);
                params.put(parts[0], URLDecoder.decode(parts[1], StandardCharsets.UTF_8));
            }
            if (!"GET".equals(exchange.getRequestMethod()) || params.size() != 4
                    || !app.equals(params.get("appid")) || !"secret-marker+&".equals(params.get("secret"))
                    || !"authorization_code".equals(params.get("grant_type"))) {
                exchange.sendResponseHeaders(400, -1);
                return;
            }
            String reply = replies.remove(params.get("js_code"));
            if (reply == null) {
                reply = "{\"errcode\":40029,\"errmsg\":\"error-marker\"}";
            }
            if ("stall".equals(reply)) {
                exchange.sendResponseHeaders(200, 0);
                try {
                    Thread.sleep(6000);
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                }
                return;
            }
            if ("redirect".equals(reply)) {
                exchange.getResponseHeaders().add("Location", "/forbidden");
                exchange.sendResponseHeaders(302, -1);
                return;
            }
            byte[] bytes = reply.getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(200, bytes.length);
            exchange.getResponseBody().write(bytes);
        }
    }

    @Override
    public void close() {
        server.stop(0);
        workers.shutdownNow();
    }
}
