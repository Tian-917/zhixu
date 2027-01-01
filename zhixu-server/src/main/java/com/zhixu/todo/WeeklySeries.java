package com.zhixu.todo;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.*;
import java.util.List;

import com.zhixu.common.web.Revision;
import com.zhixu.course.AcademicSupport;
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
public class WeeklySeries {
    record Series(String id, Template template, LocalDate firstDate, String localTime, LocalDate lastDate,
                  Instant disabledAt, long revision) implements Resource {}

    private final JdbcTemplate jdbc;
    private final AcademicSupport support;
    private final TodoValues values;
    private final Clock clock;

    WeeklySeries(JdbcTemplate jdbc, AcademicSupport support, TodoValues values, Clock clock) {
        this.jdbc = jdbc;
        this.support = support;
        this.values = values;
        this.clock = clock;
    }

    private static Series map(ResultSet row, int index) throws SQLException {
        var first = row.getObject("first_due_local", LocalDateTime.class);
        return new Series(row.getString("id"), read(row), first.toLocalDate(), first.toLocalTime().toString(),
                row.getObject("last_day", LocalDate.class), instant(row, "disabled_at"), row.getLong("revision"));
    }

    public Series get(long owner, long id) {
        return jdbc.query("SELECT * FROM todo_series WHERE user_id=? AND id=?", WeeklySeries::map, owner, id)
                .stream().findFirst().orElseThrow(NOT_FOUND::failure);
    }

    public Created<Series> create(long owner, String key, JsonNode body) {
        var rule = rule(body, null);
        return support.create(owner, "createTodoSeries", key, rule, () -> insert(owner, rule, List.of(false)),
                id -> get(owner, id));
    }

    private long insert(long owner, Rule rule, List<Boolean> skip) {
        var t = rule.template();
        values.requireActive(owner, t);
        var first = rule.firstDate().atTime(LocalTime.parse(rule.localTime()));
        long id = support.insert("""
                INSERT INTO todo_series(user_id,title,note,priority,course_id,paper_id,wrong_item_id,first_due_local,last_day)
                VALUES (?,?,?,?,?,?,?,?,?)
                """, owner, t.title(), t.note(), t.priority(), t.courseId(), t.paperId(), t.wrongItemId(), first, rule.lastDate());
        // Carry completed/deleted positions as tombstones so a changed weekday cannot revive them.
        var series = get(owner, id);
        for (int i = 0; i < skip.size(); i++) {
            if (!append(owner, series, first.plusWeeks(i), skip.get(i))) break;
        }
        if (skip.get(skip.size() - 1)) append(owner, series, first.plusWeeks(skip.size()), false);
        return id;
    }

    private boolean append(long owner, Series series, LocalDateTime local, boolean removed) {
        if (local.getYear() > 9999 || series.lastDate() != null && local.toLocalDate().isAfter(series.lastDate())) {
            return false;
        }
        var t = series.template();
        var due = utc(local.atZone(CAMPUS_ZONE).toInstant());
        jdbc.update("""
                INSERT INTO todo(user_id,title,note,priority,course_id,paper_id,wrong_item_id,series_id,occurrence_at,due_at,removed_at)
                VALUES (?,?,?,?,?,?,?,?,?,?,?)
                """, owner, t.title(), t.note(), t.priority(), t.courseId(), t.paperId(), t.wrongItemId(),
                series.id(), due, due, removed ? utc(clock.instant()) : null);
        return true;
    }

    // Caller holds the owner lock. Only the tail can advance. Undo never retracts a successor.
    void advance(long owner, String seriesId, Instant occurrence) {
        if (seriesId == null) return;
        var series = get(owner, id(seriesId));
        if (series.disabledAt() != null || !jdbc.queryForList("""
                SELECT id FROM todo WHERE user_id=? AND series_id=? AND occurrence_at>? LIMIT 1
                """, Long.class, owner, seriesId, utc(occurrence)).isEmpty()) return;
        try {
            values.requireActive(owner, series.template());
        } catch (com.zhixu.common.web.ApiError.Failure unavailable) {
            if (unavailable.error() == STATE_CONFLICT || unavailable.error() == NOT_FOUND) return;
            throw unavailable;
        }
        append(owner, series, LocalDateTime.ofInstant(occurrence, CAMPUS_ZONE).plusWeeks(1), false);
    }

    // Catch up missed weeks even when an earlier instance remains open. No unbounded future expansion.
    void catchUp(long owner, LocalDate today) {
        record Tail(Series series, Instant at, boolean closed) {}
        var rows = jdbc.query("""
                SELECT s.*, t.occurrence_at, (t.completed_at IS NOT NULL OR t.removed_at IS NOT NULL) AS closed
                FROM todo_series s JOIN todo t ON t.user_id=s.user_id AND t.series_id=s.id
                    AND t.occurrence_at=(SELECT MAX(x.occurrence_at) FROM todo x WHERE x.user_id=s.user_id AND x.series_id=s.id)
                LEFT JOIN course c ON c.user_id=s.user_id AND c.id=s.course_id
                LEFT JOIN semester m ON m.user_id=c.user_id AND m.id=c.semester_id
                LEFT JOIN wrong_item w ON w.user_id=s.user_id AND w.id=s.wrong_item_id
                LEFT JOIN paper p ON p.user_id=s.user_id AND p.id=COALESCE(s.paper_id,w.paper_id)
                WHERE s.user_id=? AND s.disabled_at IS NULL
                  AND (s.course_id IS NULL OR (c.archived_at IS NULL AND m.archived=0))
                  AND (p.id IS NULL OR (p.archived_at IS NULL AND p.current_version_id IS NOT NULL))
                """, (r, i) -> new Tail(map(r, i), instant(r, "occurrence_at"), r.getBoolean("closed")), owner);
        for (var tail : rows) {
            var next = LocalDateTime.ofInstant(tail.at(), CAMPUS_ZONE).plusWeeks(1);
            if (!tail.closed() && next.toLocalDate().isAfter(today)) continue;
            do {
                if (!append(owner, tail.series(), next, false)) break;
                next = next.plusWeeks(1);
            } while (!next.toLocalDate().isAfter(today));
        }
    }

    public Series split(long owner, long id, String tag, String from, JsonNode patch) {
        support.lock(owner);
        var old = get(owner, id);
        Revision.requireMatch(tag, old.revision());
        var at = parse(from);
        if (old.disabledAt() != null) throw VERSION_CONFLICT.failure();
        var slots = jdbc.query("""
                SELECT occurrence_at, completed_at IS NOT NULL OR removed_at IS NOT NULL AS skipped
                FROM todo WHERE user_id=? AND series_id=? AND occurrence_at>=? ORDER BY occurrence_at
                """, (r, i) -> {
                    if (i == 0 && !at.equals(instant(r, "occurrence_at"))) throw NOT_FOUND.failure();
                    return r.getBoolean("skipped");
                }, owner, id, utc(at));
        if (slots.isEmpty()) throw NOT_FOUND.failure();
        if (slots.get(0)) throw VERSION_CONFLICT.failure();
        var now = utc(clock.instant());
        jdbc.update("UPDATE todo_series SET disabled_at=?,revision=revision+1 WHERE user_id=? AND id=?", now, owner, id);
        jdbc.update("""
                UPDATE todo SET removed_at=?,revision=revision+1 WHERE user_id=? AND series_id=? AND occurrence_at>=?
                  AND completed_at IS NULL AND removed_at IS NULL
                """, now, owner, id, utc(at));
        if (patch == null) return null;
        var prior = new Rule(old.template(), at.atZone(CAMPUS_ZONE).toLocalDate(), old.localTime(), old.lastDate());
        return get(owner, insert(owner, rule(patch, prior), slots));
    }
}
