package com.zhixu.course;

import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.Set;
import java.util.function.LongFunction;
import java.util.function.LongSupplier;

import com.zhixu.common.IdempotentCreation;
import com.zhixu.common.web.ApiError;
import com.zhixu.common.web.Revision;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import static com.zhixu.common.web.ApiError.*;

@Component
class AcademicSupport {
    interface Resource {
        long revision();
    }

    record Created<T extends Resource>(T value, boolean replay) {}
    record Removal(boolean archived) {}

    private final JdbcTemplate jdbc;
    private final IdempotentCreation creation;
    private final JsonMapper json;

    AcademicSupport(JdbcTemplate jdbc, IdempotentCreation creation, JsonMapper json) {
        this.jdbc = jdbc;
        this.creation = creation;
        this.json = json;
    }

    // Same first lock as IdempotentCreation. Serialize changes to a user's template,
    // current semester and its dependent schedules, including when no child exists yet.
    void lock(long owner) {
        if (jdbc.queryForList("SELECT id FROM app_user WHERE id=? AND status='ACTIVE' FOR UPDATE",
                Long.class, owner).isEmpty()) throw UNAUTHENTICATED.failure();
    }

    long insert(String sql, Object... args) {
        jdbc.update(sql, args);
        return jdbc.queryForObject("SELECT LAST_INSERT_ID()", Long.class);
    }

    <T extends Resource> Created<T> create(long owner, String operation, String key, Object input,
                                          LongSupplier insert, LongFunction<T> read) {
        var result = creation.execute(owner, operation, key, json.writeValueAsString(input), insert);
        try {
            return new Created<>(read.apply(result.id()), result.replay());
        } catch (ApiError.Failure failure) {
            if (result.replay() && failure.error() == NOT_FOUND) throw RESOURCE_GONE.failure();
            throw failure;
        }
    }

    static <T extends Resource> ResponseEntity<T> response(T resource) {
        return ResponseEntity.ok().eTag(Revision.etag(resource.revision())).body(resource);
    }

    static <T extends Resource> ResponseEntity<T> response(Created<T> created) {
        return ResponseEntity.status(created.replay() ? 200 : 201)
                .eTag(Revision.etag(created.value().revision())).body(created.value());
    }

    static long id(String text) {
        if (text != null && text.matches("[1-9][0-9]{0,18}")) {
            try {
                return Long.parseLong(text);
            } catch (NumberFormatException overflow) {
                throw VALIDATION_ERROR.failure();
            }
        }
        throw VALIDATION_ERROR.failure();
    }

    static void fields(JsonNode body, String... allowed) {
        if (!body.isObject() || body.isEmpty() || !Set.of(allowed).containsAll(body.propertyNames())) {
            throw VALIDATION_ERROR.failure();
        }
    }

    static String field(JsonNode body, String key, String previous, int limit) {
        var value = body.get(key);
        if (value == null) return previous;
        if (value.isNull()) return null;
        if (!value.isString()) throw VALIDATION_ERROR.failure();
        var text = value.asString();
        if (text.isBlank() || text.codePointCount(0, text.length()) > limit) throw VALIDATION_ERROR.failure();
        return text;
    }

    static int number(JsonNode body, String key, int previous) {
        var value = body.get(key);
        if (value == null && previous > 0) return previous;
        if (value == null || !value.isIntegralNumber() || !value.canConvertToInt()) throw VALIDATION_ERROR.failure();
        return value.intValue();
    }

    static boolean archived(JsonNode body, boolean previous) {
        if (!body.has("archived")) return previous;
        if (!body.get("archived").isBoolean()) throw VALIDATION_ERROR.failure();
        return body.get("archived").booleanValue();
    }

    record Cursor(long owner, String filter) {
        String encode(String boundary) {
            return Base64.getUrlEncoder().withoutPadding().encodeToString(
                    (owner + "/" + filter + "/" + boundary).getBytes(StandardCharsets.UTF_8));
        }

        long decode(String value) {
            try {
                String text = new String(Base64.getUrlDecoder().decode(value), StandardCharsets.UTF_8);
                String prefix = owner + "/" + filter + "/";
                if (text.startsWith(prefix)) return id(text.substring(prefix.length()));
            } catch (IllegalArgumentException | ApiError.Failure malformed) {
                throw INVALID_CURSOR.failure();
            }
            throw INVALID_CURSOR.failure();
        }
    }
}
