package com.zhixu.course;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.Set;

import com.zhixu.common.web.ApiError;
import com.zhixu.common.web.Revision;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;

@Service
public class CourseService {
    public record Course(String id, String semesterId, String name, String teacher, String color,
                         String location, Instant archivedAt, long revision) {}

    private static final Set<String> FIELDS = Set.of("name", "teacher", "color", "location", "archived");
    private final JdbcTemplate jdbc;

    public CourseService(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public Course get(long owner, long id) {
        return find(owner, id, false);
    }

    private Course find(long owner, long id, boolean lock) {
        // Probe the owner's composite key even for a miss. Never lock another owner's primary key.
        var rows = jdbc.query("""
                SELECT id, semester_id, name, teacher, color, location, archived_at, revision
                FROM course FORCE INDEX (uq_course_owner) WHERE user_id = ? AND id = ?
                """ + (lock ? " FOR UPDATE" : ""), (row, index) -> {
            var archived = row.getObject("archived_at", LocalDateTime.class);
            return new Course(row.getString("id"), row.getString("semester_id"), row.getString("name"),
                    row.getString("teacher"), row.getString("color"), row.getString("location"),
                    archived == null ? null : archived.toInstant(ZoneOffset.UTC), row.getLong("revision"));
        }, owner, id);
        if (rows.isEmpty()) {
            throw ApiError.NOT_FOUND.failure();
        }
        return rows.get(0);
    }

    @Transactional
    public Course update(long owner, long id, String ifMatch, JsonNode patch) {
        Course current = find(owner, id, true);
        Revision.requireMatch(ifMatch, current.revision());
        if (!patch.isObject() || patch.isEmpty() || !FIELDS.containsAll(patch.propertyNames())
                || (patch.has("archived") && !patch.get("archived").isBoolean())) {
            throw ApiError.VALIDATION_ERROR.failure();
        }
        String name = field(patch, "name", current.name(), 100);
        String teacher = field(patch, "teacher", current.teacher(), 100);
        String color = field(patch, "color", current.color(), 7);
        String location = field(patch, "location", current.location(), 200);
        if (name == null || (color != null && !color.matches("#[0-9A-Fa-f]{6}"))) {
            throw ApiError.VALIDATION_ERROR.failure();
        }
        boolean archived = patch.has("archived") ? patch.get("archived").booleanValue() : current.archivedAt() != null;
        jdbc.update("""
                UPDATE course SET name = ?, teacher = ?, color = ?, location = ?,
                    archived_at = IF(?, COALESCE(archived_at, UTC_TIMESTAMP(6)), NULL), revision = revision + 1
                WHERE user_id = ? AND id = ?
                """, name, teacher, color, location, archived, owner, id);
        return get(owner, id);
    }

    private static String field(JsonNode patch, String key, String previous, int limit) {
        var value = patch.get(key);
        if (value == null) {
            return previous;
        }
        if (value.isNull()) {
            return null;
        }
        if (!value.isString()) {
            throw ApiError.VALIDATION_ERROR.failure();
        }
        var text = value.asString();
        if (text.isBlank() || text.codePointCount(0, text.length()) > limit) {
            throw ApiError.VALIDATION_ERROR.failure();
        }
        return text;
    }
}
