package com.zhixu.course;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;

import com.zhixu.common.web.ApiError;
import com.zhixu.common.web.PageQuery;
import com.zhixu.common.web.Revision;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;

import static com.zhixu.course.AcademicSupport.*;

@Service
@Transactional
public class CourseService {
    public record Course(String id, String semesterId, String name, String teacher, String color,
                         String location, Instant archivedAt, long revision) implements Resource {}

    private final JdbcTemplate jdbc;
    private final AcademicSupport support;
    private final SemesterService semesters;

    CourseService(JdbcTemplate jdbc, AcademicSupport support, SemesterService semesters) {
        this.jdbc = jdbc;
        this.support = support;
        this.semesters = semesters;
    }

    private static Course map(ResultSet row, int index) throws SQLException {
        var archived = row.getObject("archived_at", LocalDateTime.class);
        return new Course(row.getString("id"), row.getString("semester_id"), row.getString("name"),
                row.getString("teacher"), row.getString("color"), row.getString("location"),
                archived == null ? null : archived.toInstant(ZoneOffset.UTC), row.getLong("revision"));
    }

    public Course get(long owner, long id) {
        return jdbc.query("SELECT * FROM course FORCE INDEX (uq_course_owner) WHERE user_id=? AND id=?",
                CourseService::map, owner, id).stream().findFirst().orElseThrow(ApiError.NOT_FOUND::failure);
    }

    public enum Status { ACTIVE, ARCHIVED, ALL }

    public PageQuery.Page<Course> list(long owner, String semester, Status status, PageQuery page) {
        var cursor = new Cursor(owner, "courses/" + semester + "/" + status);
        String sql = "SELECT c.* FROM course c JOIN semester m ON m.user_id=c.user_id AND m.id=c.semester_id "
                + "WHERE c.user_id=?";
        var args = new ArrayList<Object>();
        args.add(owner);
        if (semester != null) {
            semesters.get(owner, id(semester));
            sql += " AND c.semester_id=?";
            args.add(semester);
        }
        sql += switch (status) {
            case ACTIVE -> " AND c.archived_at IS NULL AND m.archived=0";
            case ARCHIVED -> " AND (c.archived_at IS NOT NULL OR m.archived=1)";
            case ALL -> "";
        };
        if (page.cursor() != null) {
            long last = cursor.decode(page.cursor());
            var boundaryArgs = new ArrayList<>(args);
            boundaryArgs.add(last);
            var row = jdbc.query(sql + " AND c.id=?", CourseService::map, boundaryArgs.toArray())
                    .stream().findFirst().orElseThrow(ApiError.INVALID_CURSOR::failure);
            if (row.archivedAt() == null) {
                sql += " AND (c.archived_at IS NOT NULL OR c.id>?)";
            } else {
                sql += " AND (c.archived_at>? OR (c.archived_at=? AND c.id>?))";
                var time = LocalDateTime.ofInstant(row.archivedAt(), ZoneOffset.UTC);
                args.add(time);
                args.add(time);
            }
            args.add(last);
        }
        args.add(page.fetchSize());
        return page.page(jdbc.query(sql + " ORDER BY c.archived_at,c.id LIMIT ?", CourseService::map, args.toArray()),
                row -> cursor.encode(row.id()));
    }

    private record Details(String name, String teacher, String color, String location) {}

    private static Details details(JsonNode patch, Course current) {
        String name = field(patch, "name", current.name(), 100);
        String teacher = field(patch, "teacher", current.teacher(), 100);
        String color = field(patch, "color", current.color(), 7);
        String location = field(patch, "location", current.location(), 200);
        if (name == null || (color != null && !color.matches("#[0-9A-Fa-f]{6}"))) {
            throw ApiError.VALIDATION_ERROR.failure();
        }
        return new Details(name, teacher, color, location);
    }

    public Created<Course> create(long owner, String key, JsonNode body) {
        fields(body, "semesterId", "name", "teacher", "color", "location");
        long semester = id(field(body, "semesterId", null, 19));
        var value = details(body, new Course(null, null, null, null, null, null, null, 0));
        return support.create(owner, "createCourse", key, List.of(semester, value), () -> {
            semesters.get(owner, semester).requireActive();
            return support.insert("""
                    INSERT INTO course(user_id,semester_id,name,teacher,color,location) VALUES (?,?,?,?,?,?)
                    """, owner, semester, value.name(), value.teacher(), value.color(), value.location());
        }, id -> get(owner, id));
    }

    public Course update(long owner, long id, String ifMatch, JsonNode patch) {
        support.lock(owner);
        Course current = get(owner, id);
        Revision.requireMatch(ifMatch, current.revision());
        fields(patch, "name", "teacher", "color", "location", "archived");
        var value = details(patch, current);
        boolean archived = archived(patch, current.archivedAt() != null);
        jdbc.update("""
                UPDATE course SET name = ?, teacher = ?, color = ?, location = ?,
                    archived_at = IF(?, COALESCE(archived_at, UTC_TIMESTAMP(6)), NULL), revision = revision + 1
                WHERE user_id = ? AND id = ?
                """, value.name(), value.teacher(), value.color(), value.location(), archived, owner, id);
        return get(owner, id);
    }

    public Removal delete(long owner, long id, String tag) {
        support.lock(owner);
        Revision.requireMatch(tag, get(owner, id).revision());
        // V2 uses RESTRICT for every reference, including papers and future history.
        // MySQL rolls back only this statement on a parent-key violation.
        try {
            jdbc.update("DELETE FROM course WHERE user_id=? AND id=?", owner, id);
            return new Removal(false);
        } catch (DataIntegrityViolationException referenced) {
            if (!(referenced.getMostSpecificCause() instanceof SQLException sql) || sql.getErrorCode() != 1451) {
                throw referenced;
            }
            jdbc.update("""
                    UPDATE course SET archived_at=COALESCE(archived_at, UTC_TIMESTAMP(6)),revision=revision+1
                    WHERE user_id=? AND id=?
                    """, owner, id);
            return new Removal(true);
        }
    }
}
