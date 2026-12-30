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
public class AcademicSupport {
    public interface Resource {
        long revision();
    }

    public record Created<T extends Resource>(T value, boolean replay) {}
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
    public void lock(long owner) {
        if (jdbc.queryForList("SELECT id FROM app_user WHERE id=? AND status='ACTIVE' FOR UPDATE",
                Long.class, owner).isEmpty()) throw UNAUTHENTICATED.failure();
    }

    public void requireActive(long owner, long course, String paperId) {
        boolean active = jdbc.query("""
                SELECT c.archived_at IS NULL AND m.archived=0
                FROM course c JOIN semester m ON m.user_id=c.user_id AND m.id=c.semester_id
                WHERE c.user_id=? AND c.id=?
                """, (r, i) -> r.getBoolean(1), owner, course).stream().findFirst().orElseThrow(NOT_FOUND::failure);
        if (!active) throw STATE_CONFLICT.failure();
        if (paperId != null && jdbc.queryForList("""
                SELECT p.id FROM paper p JOIN paper_version v ON v.user_id=p.user_id AND v.paper_id=p.id
                  AND v.id=p.current_version_id AND v.published_at IS NOT NULL
                WHERE p.user_id=? AND p.course_id=? AND p.id=? AND p.archived_at IS NULL
                """, Long.class, owner, course, id(paperId)).isEmpty()) throw NOT_FOUND.failure();
    }

    public long insert(String sql, Object... args) {
        jdbc.update(sql, args);
        return jdbc.queryForObject("SELECT LAST_INSERT_ID()", Long.class);
    }

    public <T extends Resource> Created<T> create(long owner, String operation, String key, Object input,
                                          LongSupplier insert, LongFunction<T> read) {
        var result = creation.execute(owner, operation, key, json.writeValueAsString(input), insert);
        try {
            return new Created<>(read.apply(result.id()), result.replay());
        } catch (ApiError.Failure failure) {
            if (result.replay() && failure.error() == NOT_FOUND) throw RESOURCE_GONE.failure();
            throw failure;
        }
    }

    public static <T extends Resource> ResponseEntity<T> response(T resource) {
        return ResponseEntity.ok().eTag(Revision.etag(resource.revision())).body(resource);
    }

    public static <T extends Resource> ResponseEntity<T> response(Created<T> created) {
        return ResponseEntity.status(created.replay() ? 200 : 201)
                .eTag(Revision.etag(created.value().revision())).body(created.value());
    }

    public static long id(String text) {
        if (text != null && text.matches("[1-9][0-9]{0,18}")) {
            try {
                return Long.parseLong(text);
            } catch (NumberFormatException overflow) {
                throw VALIDATION_ERROR.failure();
            }
        }
        throw VALIDATION_ERROR.failure();
    }

    public static void fields(JsonNode body, String... allowed) {
        if (!body.isObject() || body.isEmpty() || !Set.of(allowed).containsAll(body.propertyNames())) {
            throw VALIDATION_ERROR.failure();
        }
    }

    public static String field(JsonNode body, String key, String previous, int limit) {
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

    public record Cursor(long owner, String filter) {
        public String encode(String boundary) {
            return Base64.getUrlEncoder().withoutPadding().encodeToString(
                    (owner + "/" + filter + "/" + boundary).getBytes(StandardCharsets.UTF_8));
        }

        public long decode(String value) {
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
