package com.zhixu.todo;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.*;
import java.time.format.DateTimeParseException;
import java.util.Set;

import com.zhixu.course.AcademicSupport;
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
    private final AcademicSupport support;

    TodoValues(JdbcTemplate jdbc, AcademicSupport support) {
        this.support = support;
        this.jdbc = jdbc;
    }

    static Template read(ResultSet row) throws SQLException {
        return new Template(row.getString("title"), row.getString("note"), row.getString("priority"),
                row.getString("course_id"), row.getString("paper_id"), row.getString("wrong_item_id"));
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
        support.requireActive(owner, course, t.paperId());
        if (t.wrongItemId() != null && jdbc.queryForList("""
                SELECT w.id FROM wrong_item w JOIN paper p ON p.user_id=w.user_id AND p.id=w.paper_id
                WHERE w.user_id=? AND w.course_id=? AND w.id=? AND p.archived_at IS NULL
                """, Long.class, owner, course, id(t.wrongItemId())).isEmpty()) throw NOT_FOUND.failure();
    }
}
