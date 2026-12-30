package com.zhixu.todo;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.*;
import java.time.format.DateTimeParseException;
import java.util.Set;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;

import static com.zhixu.common.web.ApiError.*;
import static com.zhixu.course.AcademicSupport.*;

@Component
class TodoValues {
    record Template(String title, String note, String priority, String courseId, String paperId, String wrongItemId) {}
    record Rule(Template template, LocalDate firstDate, String localTime, LocalDate lastDate) {}

    private final JdbcTemplate jdbc;

    TodoValues(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    static Template read(ResultSet row) throws SQLException {
        return new Template(row.getString("title"), row.getString("note"), row.getString("priority"),
                row.getString("course_id"), row.getString("paper_id"), row.getString("wrong_item_id"));
    }

    static LocalDateTime utc(Instant value) {
        return value == null ? null : LocalDateTime.ofInstant(value, ZoneOffset.UTC);
    }

    static Instant instant(ResultSet row, String column) throws SQLException {
        var value = row.getObject(column, LocalDateTime.class);
        return value == null ? null : value.toInstant(ZoneOffset.UTC);
    }

    static Instant parse(String value) {
        if (value == null) return null;
        try {
            if (!value.matches("[1-9]\\d{3}-\\d\\d-\\d\\dT[0-2]\\d:[0-5]\\d:[0-5]\\d(\\.\\d{1,6})?Z")) {
                throw VALIDATION_ERROR.failure();
            }
            return LocalDateTime.parse(value.substring(0, value.length() - 1)).toInstant(ZoneOffset.UTC);
        } catch (DateTimeParseException invalid) {
            throw VALIDATION_ERROR.failure();
        }
    }

    static Template template(JsonNode body, Template previous) {
        var old = previous == null ? new Template(null, null, "NORMAL", null, null, null) : previous;
        var t = new Template(field(body, "title", old.title(), 160), field(body, "note", old.note(), 10000),
                field(body, "priority", old.priority(), 8), field(body, "courseId", old.courseId(), 19),
                field(body, "paperId", old.paperId(), 19), field(body, "wrongItemId", old.wrongItemId(), 19));
        if (t.title() == null || t.priority() == null || !Set.of("LOW", "NORMAL", "HIGH").contains(t.priority())) {
            throw VALIDATION_ERROR.failure();
        }
        if ((t.paperId() != null || t.wrongItemId() != null) && t.courseId() == null
                || t.paperId() != null && t.wrongItemId() != null) throw INVALID_CONTENT.failure();
        return t;
    }

    static Rule rule(JsonNode body, Rule previous) {
        fields(body, "template", "firstDate", "localTime", "lastDate");
        Template template = previous == null ? null : previous.template();
        if (body.has("template")) {
            var node = body.get("template");
            fields(node, "title", "note", "priority", "courseId", "paperId", "wrongItemId");
            template = template(node, null);
        }
        var first = field(body, "firstDate", previous == null ? null : previous.firstDate().toString(), 10);
        var time = field(body, "localTime", previous == null ? null : previous.localTime(), 5);
        var last = field(body, "lastDate", previous == null || previous.lastDate() == null
                ? null : previous.lastDate().toString(), 10);
        if (template == null || first == null || time == null || !time.matches("([01][0-9]|2[0-3]):[0-5][0-9]")) {
            throw VALIDATION_ERROR.failure();
        }
        try {
            var start = LocalDate.parse(first);
            var end = last == null ? null : LocalDate.parse(last);
            if (start.getYear() < 1001 || end != null && end.isBefore(start)) throw INVALID_CONTENT.failure();
            return new Rule(template, start, time, end);
        } catch (DateTimeParseException invalid) {
            throw VALIDATION_ERROR.failure();
        }
    }

    void requireActive(long owner, Template t) {
        if (t.courseId() == null) return;
        long course = id(t.courseId());
        boolean active = jdbc.query("""
                SELECT c.archived_at IS NULL AND m.archived=0
                FROM course c JOIN semester m ON m.user_id=c.user_id AND m.id=c.semester_id
                WHERE c.user_id=? AND c.id=?
                """, (r, i) -> r.getBoolean(1), owner, course).stream().findFirst().orElseThrow(NOT_FOUND::failure);
        if (!active) throw STATE_CONFLICT.failure();
        if (t.paperId() != null && jdbc.queryForList("""
                SELECT p.id FROM paper p JOIN paper_version v ON v.user_id=p.user_id AND v.paper_id=p.id
                  AND v.id=p.current_version_id AND v.published_at IS NOT NULL
                WHERE p.user_id=? AND p.course_id=? AND p.id=? AND p.archived_at IS NULL
                """, Long.class, owner, course, id(t.paperId())).isEmpty()) throw NOT_FOUND.failure();
        if (t.wrongItemId() != null && jdbc.queryForList("""
                SELECT id FROM wrong_item WHERE user_id=? AND course_id=? AND id=?
                """, Long.class, owner, course, id(t.wrongItemId())).isEmpty()) throw NOT_FOUND.failure();
    }
}
