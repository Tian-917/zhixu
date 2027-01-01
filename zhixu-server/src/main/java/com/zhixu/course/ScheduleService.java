package com.zhixu.course;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Clock;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import com.zhixu.common.web.PageQuery;
import com.zhixu.common.web.Revision;
import com.zhixu.config.TimeConfiguration;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;

import static com.zhixu.common.web.ApiError.*;
import static com.zhixu.course.AcademicSupport.*;

@Service
@Transactional
public class ScheduleService {
    public record Schedule(String id, String courseId, String semesterId, int weekday, int startSlot, int endSlot,
                           int startWeek, int endWeek, String weekPattern, String location, long revision)
            implements Resource {
        boolean occurs(int week) {
            return startWeek <= week && week <= endWeek
                    && ("ALL".equals(weekPattern) || (week % 2 == 1 ? "ODD" : "EVEN").equals(weekPattern));
        }
    }

    public record Lesson(String courseId, String scheduleId, LocalDate onDate, String startsAt, String endsAt,
                         int startSlot, int endSlot, String courseName, String location, String teacher, String color,
                         List<String> conflictScheduleIds) {}
    public record Timetable(String semesterId, int week, LocalDate firstDay, List<Lesson> lessons) {}

    private final JdbcTemplate jdbc;
    private final AcademicSupport support;
    private final CourseService courses;
    private final SemesterService semesters;
    private final Clock clock;

    ScheduleService(JdbcTemplate jdbc, AcademicSupport support, CourseService courses,
                    SemesterService semesters, Clock clock) {
        this.jdbc = jdbc;
        this.support = support;
        this.courses = courses;
        this.semesters = semesters;
        this.clock = clock;
    }

    private static Schedule map(ResultSet row, int i) throws SQLException {
        return new Schedule(row.getString("id"), row.getString("course_id"), row.getString("semester_id"),
                row.getInt("weekday"), row.getInt("start_slot"), row.getInt("end_slot"), row.getInt("start_week"),
                row.getInt("end_week"), row.getString("week_pattern"), row.getString("location"), row.getLong("revision"));
    }

    public Schedule get(long owner, long id) {
        return jdbc.query("SELECT * FROM schedule WHERE user_id=? AND id=?", ScheduleService::map, owner, id)
                .stream().findFirst().orElseThrow(NOT_FOUND::failure);
    }

    public PageQuery.Page<Schedule> list(long owner, long course, PageQuery page) {
        courses.get(owner, course);
        var cursor = new Cursor(owner, "schedules/" + course);
        long after = page.cursor() == null ? 0 : cursor.decode(page.cursor());
        return page.page(jdbc.query("""
                SELECT * FROM schedule WHERE user_id=? AND course_id=? AND id>? ORDER BY id LIMIT ?
                """, ScheduleService::map, owner, course, after, page.fetchSize()), row -> cursor.encode(row.id()));
    }

    private static Schedule parse(JsonNode body, Schedule old) {
        fields(body, "weekday", "startSlot", "endSlot", "startWeek", "endWeek", "weekPattern", "location");
        var value = new Schedule(old.id(), old.courseId(), old.semesterId(), number(body, "weekday", old.weekday()),
                number(body, "startSlot", old.startSlot()), number(body, "endSlot", old.endSlot()),
                number(body, "startWeek", old.startWeek()), number(body, "endWeek", old.endWeek()),
                field(body, "weekPattern", old.weekPattern(), 4), field(body, "location", old.location(), 200),
                old.revision());
        if (value.weekday() < 1 || value.weekday() > 7 || value.weekPattern() == null
                || !Set.of("ALL", "ODD", "EVEN").contains(value.weekPattern())) throw VALIDATION_ERROR.failure();
        if (value.startSlot() < 1 || value.startSlot() > value.endSlot()) throw INVALID_SLOT.failure();
        // The first matching week is either the lower bound or the next week.
        if (value.startWeek() < 1 || value.startWeek() > value.endWeek() || value.endWeek() > 30
                || (!value.occurs(value.startWeek())
                && !value.occurs(value.startWeek() + 1))) throw INVALID_WEEK.failure();
        return value;
    }

    private SemesterService.Semester active(long owner, Schedule value) {
        var course = courses.get(owner, id(value.courseId()));
        if (course.archivedAt() != null) throw STATE_CONFLICT.failure();
        var semester = semesters.get(owner, id(course.semesterId()));
        semester.requireActive();
        if (value.endSlot() > semester.slots().size()) throw INVALID_SLOT.failure();
        if (value.endWeek() > semester.totalWeeks()) throw INVALID_WEEK.failure();
        return semester;
    }

    public Created<Schedule> create(long owner, long course, String key, JsonNode body) {
        var value = parse(body, new Schedule(null, Long.toString(course), null, 0, 0, 0, 0, 0, null, null, 0));
        return support.create(owner, "createSchedule", key, value, () -> {
            var semester = active(owner, value);
            return support.insert("""
                    INSERT INTO schedule(user_id,semester_id,course_id,weekday,start_slot,end_slot,
                        start_week,end_week,week_pattern,location) VALUES (?,?,?,?,?,?,?,?,?,?)
                    """, owner, semester.id(), course, value.weekday(), value.startSlot(), value.endSlot(),
                    value.startWeek(), value.endWeek(), value.weekPattern(), value.location());
        }, id -> get(owner, id));
    }

    public Schedule update(long owner, long id, String tag, JsonNode body) {
        support.lock(owner);
        var old = get(owner, id);
        Revision.requireMatch(tag, old.revision());
        var value = parse(body, old);
        active(owner, value);
        jdbc.update("""
                UPDATE schedule SET weekday=?,start_slot=?,end_slot=?,start_week=?,end_week=?,week_pattern=?,
                    location=?,revision=revision+1 WHERE user_id=? AND id=?
                """, value.weekday(), value.startSlot(), value.endSlot(), value.startWeek(), value.endWeek(),
                value.weekPattern(), value.location(), owner, id);
        return get(owner, id);
    }

    public void delete(long owner, long id, String tag) {
        support.lock(owner);
        var old = get(owner, id);
        Revision.requireMatch(tag, old.revision());
        active(owner, old);
        jdbc.update("DELETE FROM schedule WHERE user_id=? AND id=?", owner, id);
    }

    public List<Schedule> forCourse(long owner, long course) {
        return jdbc.query("SELECT * FROM schedule WHERE user_id=? AND course_id=? ORDER BY id",
                ScheduleService::map, owner, course);
    }

    // A missing term or a holiday should not suppress the other home cards.
    public Timetable today(long owner, LocalDate day) {
        return jdbc.query("""
                SELECT id,first_monday,total_weeks FROM semester WHERE current_owner=? AND archived=0
                """, (r, i) -> {
            var first = r.getObject("first_monday", LocalDate.class);
            long selected = 1 + Math.floorDiv(ChronoUnit.DAYS.between(first, day), 7);
            return new Timetable(r.getString("id"), selected < 1 || selected > r.getInt("total_weeks")
                    ? 0 : (int) selected, first, List.of());
        }, owner).stream().findFirst().map(term -> {
            if (term.week() == 0) return term;
            var table = timetable(owner, term.semesterId(), term.firstDay(), term.week());
            return new Timetable(term.semesterId(), term.week(), table.firstDay(),
                    table.lessons().stream().filter(l -> day.equals(l.onDate())).toList());
        }).orElse(new Timetable(null, 0, null, List.of()));
    }

    public Timetable week(long owner, String semesterId, Integer week, String date) {
        if (week != null && date != null) throw VALIDATION_ERROR.failure();
        var semester = semesterId == null ? semesters.current(owner) : semesters.get(owner, id(semesterId));
        semester.requireActive();
        LocalDate day = date == null ? LocalDate.now(clock.withZone(TimeConfiguration.CAMPUS_ZONE))
                : SemesterService.date(date);
        LocalDate first = semester.firstMonday();
        long selected = week != null ? week : 1 + Math.floorDiv(ChronoUnit.DAYS.between(first, day), 7);
        if (selected < 1 || selected > semester.totalWeeks()) throw OUTSIDE_TEACHING_WEEKS.failure();
        return timetable(owner, semester.id(), first, selected);
    }

    private Timetable timetable(long owner, String semesterId, LocalDate first, long selected) {
        LocalDate monday = first.plusWeeks(selected - 1);
        var lessons = jdbc.query("""
                SELECT s.*, c.name, c.teacher, c.color, COALESCE(s.location,c.location) AS room,
                       b.starts_at, e.ends_at
                FROM schedule s JOIN course c ON c.user_id=s.user_id AND c.id=s.course_id
                JOIN lesson_slot b ON b.user_id=s.user_id AND b.semester_id=s.semester_id AND b.slot_no=s.start_slot
                JOIN lesson_slot e ON e.user_id=s.user_id AND e.semester_id=s.semester_id AND e.slot_no=s.end_slot
                WHERE s.user_id=? AND s.semester_id=? AND c.archived_at IS NULL
                    AND ? BETWEEN s.start_week AND s.end_week AND s.week_pattern IN ('ALL',?)
                ORDER BY s.weekday,s.start_slot,s.id
                """, (r, i) -> new Lesson(r.getString("course_id"), r.getString("id"),
                        monday.plusDays(r.getInt("weekday") - 1), r.getString("starts_at").substring(0, 5),
                        r.getString("ends_at").substring(0, 5), r.getInt("start_slot"), r.getInt("end_slot"),
                        r.getString("name"), r.getString("room"), r.getString("teacher"), r.getString("color"),
                        new ArrayList<>()), owner, semesterId, selected, selected % 2 == 1 ? "ODD" : "EVEN");
        for (int i = 0; i < lessons.size(); i++) {
            var left = lessons.get(i);
            for (int j = i + 1; j < lessons.size(); j++) {
                var right = lessons.get(j);
                if (!right.onDate().equals(left.onDate()) || right.startSlot() > left.endSlot()) break;
                left.conflictScheduleIds().add(right.scheduleId());
                right.conflictScheduleIds().add(left.scheduleId());
            }
        }
        return new Timetable(semesterId, (int) selected, monday, lessons);
    }
}
