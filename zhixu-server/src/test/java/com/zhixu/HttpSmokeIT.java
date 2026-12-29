package com.zhixu;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;
import com.zhixu.common.web.WebContractTest;
import tools.jackson.databind.json.JsonMapper;

import static org.junit.jupiter.api.Assertions.*;

@Import(WebContractTest.Fixture.class)
@ActiveProfiles("test")
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = "server.address=127.0.0.1")
@ExtendWith(OutputCaptureExtension.class)
class HttpSmokeIT {
    @Value("${local.server.port}")
    int port;

    private final HttpClient client = HttpClient.newHttpClient();
    private final JsonMapper json = JsonMapper.builder().build();

    private HttpResponse<String> get(String path) throws Exception {
        var request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path))
                .timeout(Duration.ofSeconds(5))
                .header("Authorization", "Bearer token-marker")
                .header("X-Request-Id", "untrusted-marker")
                .build();
        return client.send(request, HttpResponse.BodyHandlers.ofString());
    }

    @Test
    void exposesOnlyStatus() throws Exception {
        var health = get("/actuator/health");
        assertEquals(200, health.statusCode());
        assertEquals(json.readTree("{\"status\":\"UP\"}"), json.readTree(health.body()));
        UUID.fromString(health.headers().firstValue("X-Request-Id").orElseThrow());
        for (String path : new String[] {"/actuator", "/actuator/health/db", "/actuator/health/ping",
                "/actuator/health/liveness", "/actuator/env", "/actuator/metrics"}) {
            assertEquals(404, get(path).statusCode(), path);
        }
    }

    @Test
    void correlatesFailureWithoutLoggingValues(CapturedOutput output) throws Exception {
        var failure = get("/fail?openid=query-marker");
        assertEquals(500, failure.statusCode());
        var id = failure.headers().firstValue("X-Request-Id").orElseThrow();
        var body = json.readTree(failure.body());
        assertEquals(id, body.get("requestId").asString());
        assertEquals("INTERNAL_ERROR", body.get("code").asString());
        assertFalse(failure.body().contains("marker"));
        String logs = output.getAll();
        assertTrue(logs.contains("requestId=" + id + " code=INTERNAL_ERROR"));
        assertFalse(logs.contains("marker"));
    }
}
