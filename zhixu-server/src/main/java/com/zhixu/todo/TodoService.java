package com.zhixu.todo;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;

import com.zhixu.common.web.PageQuery;
import com.zhixu.common.web.Revision;
import com.zhixu.course.AcademicSupport;
import com.zhixu.course.CourseService;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;

import static com.zhixu.common.UtcTime.*;
import static com.zhixu.common.web.ApiError.*;
import static com.zhixu.config.TimeConfiguration.CAMPUS_ZONE;
import static com.zhixu.course.AcademicSupport.*;
import static com.zhixu.todo.TodoValues.*;

@Service
@Transactional
public class TodoService {
    enum View { ACTIVE, TODAY, FUTURE, NO_DEADLINE, OVERDUE, COMPLETED, ALL }

    public record Todo(String id, String title, String note, String priority, String courseId, String paperId,
                String wrongItemId, String seriesId, Instant occurrenceAt, Instant dueAt, Instant completedAt,
                boolean overdue, long revision) implements Resource {}

    private final JdbcTemplate jdbc;
    private final AcademicSupport support;
    private final CourseService courses;
    private final TodoValues values;
    private final WeeklySeries weekly;
    private final Clock clock;

    TodoService(JdbcTemplate jdbc, AcademicSupport support, CourseService courses, TodoValues values,
                WeeklySeries weekly, Clock clock) {
        this.jdbc = jdbc;
        this.support = support;
        this.courses = courses;
        this.values = values;
        this.weekly = weekly;
        this.clock = clock;
    }

    private Instant now() {
        return clock.instant().truncatedTo(ChronoUnit.MICROS);
    }

    private static Todo map(ResultSet row, Instant now) throws SQLException {
        var t = read(row);
        var due = instant(row, "due_at");
        var done = instant(row, "completed_at");
        return new Todo(row.getString("id"), t.title(), t.note(), t.priority(), t.courseId(), t.paperId(),
                t.wrongItemId(), row.getString("series_id"), instant(row, "occurrence_at"), due, done,
                done == null && due != null && due.isBefore(now), row.getLong("revision"));
    }

    // The overview takes the owner lock before reading any cards.
    public List<Todo> preview(long owner, Long course, Instant now) {
        weekly.catchUp(owner, now.atZone(CAMPUS_ZONE).toLocalDate());
        String scope = course == null ? """
                 AND (course_id IS NULL OR course_id IN (
                   SELECT c.id FROM course c JOIN semester s ON s.current_owner=c.user_id AND s.id=c.semester_id
                   WHERE c.user_id=? AND c.archived_at IS NULL))
                """ : " AND course_id=?";
        return jdbc.query("""
                SELECT * FROM todo WHERE user_id=? AND removed_at IS NULL AND completed_at IS NULL
                """ + scope + " ORDER BY due_at IS NULL,due_at,id LIMIT 10",
                (r, i) -> map(r, now), owner, course == null ? owner : course);
    }

    public Todo get(long owner, long id) {
        return jdbc.query("SELECT * FROM todo WHERE user_id=? AND id=? AND removed_at IS NULL",
                (r, i) -> map(r, now()), owner, id).stream().findFirst().orElseThrow(NOT_FOUND::failure);
    }

    public PageQuery.Page<Todo> list(long owner, String course, View view, PageQuery page) {
        support.lock(owner);
        var now = now();
        var today = now.atZone(CAMPUS_ZONE).toLocalDate();
        var cursor = new Cursor(owner, "todos/" + course + "/" + view);
        var args = new ArrayList<Object>();
        String sql = "SELECT * FROM todo WHERE user_id=? AND removed_at IS NULL";
        args.add(owner);
        if (course != null) {
            courses.get(owner, id(course));
            sql += " AND course_id=?";
            args.add(course);
        }
        if (page.cursor() == null) weekly.catchUp(owner, today);
        if (view != View.ALL && view != View.COMPLETED) sql += " AND completed_at IS NULL";
        sql += switch (view) {
            case TODAY -> {
                args.add(utc(today.atStartOfDay(CAMPUS_ZONE).toInstant()));
                args.add(utc(today.plusDays(1).atStartOfDay(CAMPUS_ZONE).toInstant()));
                yield " AND due_at>=? AND due_at<?";
            }
            case FUTURE -> {
                args.add(utc(today.plusDays(1).atStartOfDay(CAMPUS_ZONE).toInstant()));
                yield " AND due_at>=?";
            }
            case OVERDUE -> {
                args.add(utc(now));
                yield " AND due_at<?";
            }
            case NO_DEADLINE -> " AND due_at IS NULL";
            case COMPLETED -> " AND completed_at IS NOT NULL";
            default -> "";
        };
        if (page.cursor() != null) {
            var boundary = new ArrayList<>(args);
            boundary.add(cursor.decode(page.cursor()));
            var last = jdbc.query(sql + " AND id=?", (r, i) -> map(r, now), boundary.toArray())
                    .stream().findFirst().orElseThrow(INVALID_CURSOR::failure);
            if (last.completedAt() != null) {
                sql += " AND (completed_at<? OR (completed_at=? AND id>?))";
                args.add(utc(last.completedAt()));
                args.add(utc(last.completedAt()));
            } else if (last.dueAt() == null) {
                sql += " AND (completed_at IS NOT NULL OR (due_at IS NULL AND id>?))";
            } else {
                sql += " AND (completed_at IS NOT NULL OR due_at IS NULL OR due_at>? OR (due_at=? AND id>?))";
                args.add(utc(last.dueAt()));
                args.add(utc(last.dueAt()));
            }
            args.add(last.id());
        }
        args.add(page.fetchSize());
        sql += " ORDER BY completed_at IS NOT NULL, completed_at DESC,"
                + " IF(completed_at IS NULL,due_at IS NULL,0), IF(completed_at IS NULL,due_at,NULL), id LIMIT ?";
        return page.page(jdbc.query(sql, (r, i) -> map(r, now), args.toArray()), t -> cursor.encode(t.id()));
    }

    public Created<Todo> create(long owner, String key, JsonNode body) {
        fields(body, "title", "note", "priority", "courseId", "paperId", "wrongItemId", "dueAt");
        var t = template(body, null);
        var due = parse(field(body, "dueAt", null, 30));
        record Input(Template template, Instant dueAt) {}
        return support.create(owner, "createTodo", key, new Input(t, due), () -> {
            values.requireActive(owner, t);
            return support.insert("""
                    INSERT INTO todo(user_id,title,note,priority,course_id,paper_id,wrong_item_id,due_at)
                    VALUES (?,?,?,?,?,?,?,?)
                    """, owner, t.title(), t.note(), t.priority(), t.courseId(), t.paperId(), t.wrongItemId(), utc(due));
        }, id -> get(owner, id));
    }

    public Todo update(long owner, long id, String tag, JsonNode body) {
        support.lock(owner);
        var old = get(owner, id);
        fields(body, "title", "note", "priority", "courseId", "paperId", "wrongItemId", "dueAt", "completed");
        boolean done = old.completedAt() != null;
        if (body.has("completed")) {
            if (!body.get("completed").isBoolean()) throw VALIDATION_ERROR.failure();
            done = body.get("completed").booleanValue();
            if (body.size() == 1 && done == (old.completedAt() != null)) {
                // An identical retry may still carry the version immediately before this change.
                if (old.revision() == 1 || !Revision.etag(old.revision() - 1).equals(tag)) {
                    Revision.requireMatch(tag, old.revision());
                }
                return old;
            }
        }
        Revision.requireMatch(tag, old.revision());
        var prior = new Template(old.title(), old.note(), old.priority(), old.courseId(), old.paperId(), old.wrongItemId());
        var t = template(body, prior);
        var due = body.has("dueAt") ? parse(field(body, "dueAt", null, 30)) : old.dueAt();
        if (!prior.equals(t) || !java.util.Objects.equals(due, old.dueAt())) values.requireActive(owner, t);
        var completed = done ? (old.completedAt() == null ? now() : old.completedAt()) : null;
        jdbc.update("""
                UPDATE todo SET title=?,note=?,priority=?,course_id=?,paper_id=?,wrong_item_id=?,due_at=?,
                completed_at=?,revision=revision+1 WHERE user_id=? AND id=?
                """, t.title(), t.note(), t.priority(), t.courseId(), t.paperId(), t.wrongItemId(), utc(due),
                utc(completed), owner, id);
        if (done && old.completedAt() == null) weekly.advance(owner, old.seriesId(), old.occurrenceAt());
        return get(owner, id);
    }

    public void delete(long owner, long id, String tag) {
        support.lock(owner);
        var old = get(owner, id);
        Revision.requireMatch(tag, old.revision());
        jdbc.update("UPDATE todo SET removed_at=?,revision=revision+1 WHERE user_id=? AND id=?", utc(now()), owner, id);
        weekly.advance(owner, old.seriesId(), old.occurrenceAt());
    }
}
