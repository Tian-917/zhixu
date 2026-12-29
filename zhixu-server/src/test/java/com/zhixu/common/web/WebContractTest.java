package com.zhixu.common.web;

import java.util.List;
import java.util.UUID;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.slf4j.MDC;
import org.springframework.boot.test.context.TestComponent;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.RequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.*;
import tools.jackson.databind.json.JsonMapper;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;

public class WebContractTest {
    private static final JsonMapper JSON = JsonMapper.builder().build();
    private final MockMvc mvc = MockMvcBuilders.standaloneSetup(new Fixture())
            .setControllerAdvice(new ApiExceptionHandler()).addFilters(new RequestTraceFilter())
            .setCustomArgumentResolvers(new PageResolver()).build();

    @TestComponent
    @RestController
    public static class Fixture {
        record Form(@NotBlank String name) {}

        @PostMapping("/create")
        Form create(@Valid @RequestBody Form form) {
            return form;
        }

        @GetMapping("/items")
        PageQuery list(PageQuery page) {
            return page;
        }

        @GetMapping("/find")
        int find(@RequestParam int id) {
            return id;
        }

        @GetMapping("/revision")
        String revision(@RequestHeader("If-Match") String revision) {
            Revision.requireMatch(revision, 2);
            return Revision.etag(2);
        }

        @GetMapping("/fail")
        void fail() {
            throw new IllegalStateException("password=body-marker");
        }

        @GetMapping("/trace")
        String trace() {
            return MDC.get("requestId");
        }
    }

    private void error(RequestBuilder request, int status, String code) throws Exception {
        var response = mvc.perform(request).andReturn().getResponse();
        assertEquals(status, response.getStatus());
        var body = JSON.readTree(response.getContentAsByteArray());
        assertEquals(3, body.size());
        assertEquals(code, body.get("code").asString());
        var id = response.getHeader("X-Request-Id");
        assertEquals(UUID.fromString(id).toString(), body.get("requestId").asString());
        assertFalse(body.toString().contains("marker"));
        assertNull(MDC.get("requestId"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"", " ", "0", "-1", "101", "999999999999999999999", "1.5", "abc"})
    void invalidLimit(String limit) throws Exception {
        error(get("/items").param("limit", limit), 400, "VALIDATION_ERROR");
    }

    @Test
    void boundedPageAndCursor() throws Exception {
        for (int limit : new int[] {1, 20, 100}) {
            var request = get("/items");
            if (limit != 20) {
                request.param("limit", Integer.toString(limit));
            }
            var response = mvc.perform(request).andReturn().getResponse();
            assertEquals(limit, JSON.readTree(response.getContentAsByteArray()).get("limit").asInt());
        }
        error(get("/items").param("limit", "1", "10"), 400, "VALIDATION_ERROR");
        error(get("/items").param("cursor", " "), 400, "INVALID_CURSOR");
        error(get("/items").param("cursor", "a".repeat(2049)), 400, "INVALID_CURSOR");
        var page = new PageQuery(2, null);
        assertEquals(3, page.fetchSize());
        assertEquals(new PageQuery.Page<>(List.of(1, 2), "2"), page.page(List.of(1, 2, 3), Object::toString));
        assertNull(page.page(List.of(1, 2), Object::toString).nextCursor());
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "null", "{", "{}", "{\"name\":\"  \"}"})
    void invalidBody(String input) throws Exception {
        error(post("/create").contentType(MediaType.APPLICATION_JSON).content(input), 400, "VALIDATION_ERROR");
    }

    @Test
    void bindingAndUnexpectedFailures() throws Exception {
        error(get("/find"), 400, "VALIDATION_ERROR");
        error(get("/find").param("id", "input-marker"), 400, "VALIDATION_ERROR");
        error(post("/items"), 405, "METHOD_NOT_ALLOWED");
        error(post("/create").contentType(MediaType.TEXT_PLAIN).content("input-marker"), 415, "UNSUPPORTED_MEDIA");
        error(get("/fail").header("Authorization", "Bearer token-marker"), 500, "INTERNAL_ERROR");
    }

    @Test
    void revisionErrors() throws Exception {
        error(get("/revision"), 428, "VERSION_REQUIRED");
        error(get("/revision").header("If-Match", "bad"), 400, "VALIDATION_ERROR");
        error(get("/revision").header("If-Match", "\"1\""), 412, "VERSION_CONFLICT");
        assertEquals("\"2\"", mvc.perform(get("/revision").header("If-Match", "\"2\""))
                .andReturn().getResponse().getContentAsString());
    }

    @Test
    void traceIsGeneratedAndScopedToRequest() throws Exception {
        var first = mvc.perform(get("/trace").header("X-Request-Id", "untrusted")).andReturn().getResponse();
        String id = first.getHeader("X-Request-Id");
        assertEquals(UUID.fromString(id).toString(), first.getContentAsString());
        assertNull(MDC.get("requestId"));
        assertNotEquals(id, mvc.perform(get("/trace")).andReturn().getResponse().getHeader("X-Request-Id"));
    }
}
