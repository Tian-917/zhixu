package com.zhixu.exam;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.*;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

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

@Service
@Transactional
public class ExamService {
    public enum Status { UPCOMING, IN_PROGRESS, ENDED, CANCELLED }

    public record Exam(String id, String title, String courseId, String courseName, String reviewPaperId,
                Instant startsAt, Instant endsAt, String location, String seat, String note,
                Instant cancelledAt, Status status, long remainingDays, boolean overlaps, long revision)
            implements Resource {}
    public record Next(Exam upcomingExam, List<Exam> ongoingExams) {}

    private static final String SELECT = """
            SELECT e.*, c.name AS course_name, e.cancelled_at IS NULL AND EXISTS (
              SELECT 1 FROM exam x WHERE x.user_id=e.user_id AND x.id<>e.id AND x.cancelled_at IS NULL
                AND x.starts_at<e.ends_at AND x.ends_at>e.starts_at
            ) AS overlaps_exam
            FROM exam e LEFT JOIN course c ON c.user_id=e.user_id AND c.id=e.course_id
            WHERE e.user_id=?
            """;
    private static final String ORDER = " ORDER BY e.starts_at,e.id";
    private static final DateTimeFormatter LOCAL = DateTimeFormatter.ofPattern("uuuu-MM-dd HH:mm").withZone(CAMPUS_ZONE);

    private final JdbcTemplate jdbc;
    private final AcademicSupport support;
    private final CourseService courses;
    private final Clock clock;

    ExamService(JdbcTemplate jdbc, AcademicSupport support, CourseService courses, Clock clock) {
        this.jdbc = jdbc;
        this.support = support;
        this.courses = courses;
        this.clock = clock;
    }

    private Instant now() {
        return clock.instant().truncatedTo(ChronoUnit.MICROS);
    }

    private static Exam map(ResultSet row, Instant now) throws SQLException {
        var start = instant(row, "starts_at");
        var end = instant(row, "ends_at");
        var cancelled = instant(row, "cancelled_at");
        var status = cancelled != null ? Status.CANCELLED : now.isBefore(start) ? Status.UPCOMING
                : now.isBefore(end) ? Status.IN_PROGRESS : Status.ENDED;
        long days = status == Status.UPCOMING ? ChronoUnit.DAYS.between(
                now.atZone(CAMPUS_ZONE).toLocalDate(), start.atZone(CAMPUS_ZONE).toLocalDate()) : 0;
        return new Exam(row.getString("id"), row.getString("title"), row.getString("course_id"),
                row.getString("course_name"), row.getString("review_paper_id"), start, end,
                row.getString("location"), row.getString("seat"), row.getString("note"), cancelled, status,
                days, row.getBoolean("overlaps_exam"), row.getLong("revision"));
    }

    public Exam get(long owner, long id) {
        var now = now();
        return jdbc.query(SELECT + " AND e.id=?", (r, i) -> map(r, now), owner, id)
                .stream().findFirst().orElseThrow(NOT_FOUND::failure);
    }

    public Next next(long owner) {
        return next(owner, now(), false);
    }

    public Next next(long owner, Instant now, boolean home) {
        var time = utc(now);
        var active = SELECT + """
                 AND e.cancelled_at IS NULL AND c.archived_at IS NULL
                 AND (e.course_id IS NULL OR EXISTS (
                   SELECT 1 FROM semester s WHERE s.user_id=e.user_id AND s.id=c.semester_id AND s.archived=0))
                """;
        if (home) active += " AND (e.course_id IS NULL OR c.semester_id IN"
                + " (SELECT id FROM semester WHERE current_owner=e.user_id))";
        var upcoming = jdbc.query(active + " AND e.starts_at>?" + ORDER + " LIMIT 1",
                (r, i) -> map(r, now), owner, time);
        var ongoing = jdbc.query(active + " AND e.starts_at<=? AND e.ends_at>?" + ORDER + (home ? " LIMIT 10" : ""),
                (r, i) -> map(r, now), owner, time, time);
        return new Next(upcoming.isEmpty() ? null : upcoming.get(0), ongoing);
    }

    public PageQuery.Page<Exam> list(long owner, String course, String month, Status status, PageQuery page) {
        var now = now();
        var cursor = new Cursor(owner, "exams/" + course + "/" + month + "/" + status);
        var args = new ArrayList<Object>();
        args.add(owner);
        String sql = SELECT;
        if (course != null) {
            courses.get(owner, id(course));
            sql += " AND e.course_id=?";
            args.add(course);
        }
        if (month != null) {
            try {
                var first = YearMonth.parse(month).atDay(1);
                if (first.getYear() < 1001 || first.getYear() > 9999) throw VALIDATION_ERROR.failure();
                sql += " AND e.ends_at>? AND e.starts_at<?";
                args.add(utc(first.atStartOfDay(CAMPUS_ZONE).toInstant()));
                args.add(utc(first.plusMonths(1).atStartOfDay(CAMPUS_ZONE).toInstant()));
            } catch (DateTimeParseException invalid) {
                throw VALIDATION_ERROR.failure();
            }
        }
        if (status != null) {
            if (status != Status.CANCELLED) args.add(utc(now));
            if (status == Status.IN_PROGRESS) args.add(utc(now));
            sql += switch (status) {
                case CANCELLED -> " AND e.cancelled_at IS NOT NULL";
                case UPCOMING -> " AND e.cancelled_at IS NULL AND e.starts_at>?";
                case IN_PROGRESS -> " AND e.cancelled_at IS NULL AND e.starts_at<=? AND e.ends_at>?";
                case ENDED -> " AND e.cancelled_at IS NULL AND e.ends_at<=?";
            };
        }
        if (page.cursor() != null) {
            var boundary = new ArrayList<>(args);
            long last = cursor.decode(page.cursor());
            boundary.add(last);
            var start = jdbc.query(sql + " AND e.id=?", (r, i) -> r.getObject("starts_at", LocalDateTime.class),
                    boundary.toArray()).stream().findFirst().orElseThrow(INVALID_CURSOR::failure);
            sql += " AND (e.starts_at>? OR (e.starts_at=? AND e.id>?))";
            args.add(start);
            args.add(start);
            args.add(last);
        }
        args.add(page.fetchSize());
        return page.page(jdbc.query(sql + ORDER + " LIMIT ?", (r, i) -> map(r, now), args.toArray()),
                row -> cursor.encode(row.id()));
    }

    private record Input(String title, String course, String paper, Instant start, Instant end,
                         String location, String seat, String note, boolean acceptOverlap) {}

    private static boolean flag(JsonNode body, String name, boolean fallback) {
        if (!body.has(name)) return fallback;
        if (!body.get(name).isBoolean()) throw VALIDATION_ERROR.failure();
        return body.get(name).booleanValue();
    }

    private static Input input(JsonNode body, Exam old) {
        fields(body, "title", "courseId", "reviewPaperId", "startsAt", "endsAt", "location", "seat", "note",
                "acceptOverlap", "cancelled");
        if (old == null && body.has("cancelled")) throw VALIDATION_ERROR.failure();
        var title = field(body, "title", old == null ? null : old.title(), 160);
        var course = field(body, "courseId", old == null ? null : old.courseId(), 19);
        var start = parse(field(body, "startsAt", old == null ? null : old.startsAt().toString(), 30));
        var end = parse(field(body, "endsAt", old == null ? null : old.endsAt().toString(), 30));
        if (title == null || start == null || end == null || course == null && (old == null || body.has("courseId"))) {
            throw VALIDATION_ERROR.failure();
        }
        if (!start.isBefore(end)) throw INVALID_CONTENT.failure();
        return new Input(title, course, field(body, "reviewPaperId", old == null ? null : old.reviewPaperId(), 19),
                start, end, field(body, "location", old == null ? null : old.location(), 200),
                field(body, "seat", old == null ? null : old.seat(), 60),
                field(body, "note", old == null ? null : old.note(), 10000), flag(body, "acceptOverlap", false));
    }

    // Called under the same per-owner lock as course changes, even for the first exam.
    private void check(long owner, Input value, Exam old, boolean cancelled) {
        boolean sameTarget = old != null && Objects.equals(old.courseId(), value.course())
                && Objects.equals(old.reviewPaperId(), value.paper());
        if (value.course() == null) {
            if (value.paper() != null) throw INVALID_CONTENT.failure();
        } else if (!cancelled || !sameTarget) {
            support.requireActive(owner, id(value.course()), sameTarget ? null : value.paper());
        }
        if (cancelled || value.acceptOverlap()) return;
        var conflicts = jdbc.query("""
                SELECT e.id,e.title,e.starts_at,e.ends_at,c.name FROM exam e
                LEFT JOIN course c ON c.user_id=e.user_id AND c.id=e.course_id
                WHERE e.user_id=? AND e.cancelled_at IS NULL AND e.id<>? AND e.starts_at<? AND e.ends_at>?
                ORDER BY e.starts_at,e.id LIMIT 100
                """, (r, i) -> {
            var course = r.getString("name");
            var subject = (course == null ? "" : course + " · ") + r.getString("title");
            var range = LOCAL.format(instant(r, "starts_at")) + "–" + LOCAL.format(instant(r, "ends_at"));
            return new Detail("conflictId", subject + "　" + range, r.getString("id"));
        }, owner, old == null ? 0 : id(old.id()), utc(value.end()), utc(value.start()));
        if (!conflicts.isEmpty()) throw EXAM_OVERLAP.failure(conflicts);
    }

    public Created<Exam> create(long owner, String key, JsonNode body) {
        var v = input(body, null);
        return support.create(owner, "createExam", key, v, () -> {
            check(owner, v, null, false);
            return support.insert("""
                    INSERT INTO exam(user_id,title,course_id,review_paper_id,starts_at,ends_at,location,seat,note)
                    VALUES (?,?,?,?,?,?,?,?,?)
                    """, owner, v.title(), v.course(), v.paper(), utc(v.start()), utc(v.end()), v.location(), v.seat(), v.note());
        }, id -> get(owner, id));
    }

    public Exam update(long owner, long id, String tag, JsonNode body) {
        support.lock(owner);
        var old = get(owner, id);
        Revision.requireMatch(tag, old.revision());
        var v = input(body, old);
        boolean cancelled = flag(body, "cancelled", old.cancelledAt() != null);
        check(owner, v, old, cancelled);
        var at = cancelled ? (old.cancelledAt() == null ? now() : old.cancelledAt()) : null;
        jdbc.update("""
                UPDATE exam SET title=?,course_id=?,review_paper_id=?,starts_at=?,ends_at=?,location=?,seat=?,
                note=?,cancelled_at=?,revision=revision+1 WHERE user_id=? AND id=?
                """, v.title(), v.course(), v.paper(), utc(v.start()), utc(v.end()), v.location(), v.seat(), v.note(),
                utc(at), owner, id);
        return get(owner, id);
    }

    public void delete(long owner, long id, String tag) {
        support.lock(owner);
        Revision.requireMatch(tag, get(owner, id).revision());
        jdbc.update("DELETE FROM exam WHERE user_id=? AND id=?", owner, id);
    }
}
