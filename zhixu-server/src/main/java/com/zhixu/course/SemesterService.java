package com.zhixu.course;

import java.time.DateTimeException;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;

import com.zhixu.auth.SessionService.Me;
import com.zhixu.common.web.PageQuery;
import com.zhixu.common.web.Revision;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;

import static com.zhixu.common.web.ApiError.*;
import static com.zhixu.course.AcademicSupport.*;

@Service
@Transactional
public class SemesterService {
    public record Slot(int slotNo, String startsAt, String endsAt) {}
    public record Semester(String id, String name, LocalDate firstMonday, int totalWeeks,
                           List<Slot> slots, boolean isCurrent, boolean archived, long revision) implements Resource {
        void requireActive() {
            if (archived) throw STATE_CONFLICT.failure();
        }
    }

    private final JdbcTemplate jdbc;
    private final AcademicSupport support;

    SemesterService(JdbcTemplate jdbc, AcademicSupport support) {
        this.jdbc = jdbc;
        this.support = support;
    }

    private List<Semester> query(String suffix, Object... args) {
        var slots = new HashMap<String, List<Slot>>();
        var rows = jdbc.query("SELECT * FROM semester WHERE user_id=? " + suffix, (r, i) -> {
            String id = r.getString("id");
            slots.put(id, new ArrayList<>());
            return new Semester(id, r.getString("name"), r.getObject("first_monday", LocalDate.class),
                    r.getInt("total_weeks"), slots.get(id), r.getBoolean("is_current"),
                    r.getBoolean("archived"), r.getLong("revision"));
        }, args);
        if (!rows.isEmpty()) {
            var params = new ArrayList<Object>();
            params.add(args[0]);
            params.addAll(slots.keySet());
            jdbc.query("SELECT * FROM lesson_slot WHERE user_id=? AND semester_id IN ("
                    + String.join(",", java.util.Collections.nCopies(rows.size(), "?")) + ") ORDER BY slot_no",
                    r -> {
                        slots.get(r.getString("semester_id")).add(new Slot(r.getInt("slot_no"),
                                r.getObject("starts_at", LocalTime.class).toString(),
                                r.getObject("ends_at", LocalTime.class).toString()));
                    }, params.toArray());
        }
        return rows;
    }

    public Semester get(long owner, long id) {
        return query("AND id=?", owner, id).stream().findFirst().orElseThrow(NOT_FOUND::failure);
    }

    Semester current(long owner) {
        return query("AND current_owner=?", owner, owner).stream().findFirst()
                .orElseThrow(NO_CURRENT_SEMESTER::failure);
    }

    public PageQuery.Page<Semester> list(long owner, PageQuery page) {
        var cursor = new Cursor(owner, "semesters");
        LocalDate date = LocalDate.of(9999, 12, 31);
        long boundary = Long.MAX_VALUE;
        if (page.cursor() != null) {
            boundary = cursor.decode(page.cursor());
            date = jdbc.queryForList("SELECT first_monday FROM semester WHERE user_id=? AND id=?",
                    LocalDate.class, owner, boundary).stream().findFirst().orElseThrow(INVALID_CURSOR::failure);
        }
        return page.page(query("""
                AND (first_monday < ? OR (first_monday = ? AND id < ?))
                ORDER BY first_monday DESC, id DESC LIMIT ?
                """, owner, date, date, boundary, page.fetchSize()), row -> cursor.encode(row.id()));
    }

    public Me select(long owner, JsonNode body) {
        fields(body, "semesterId");
        String next = field(body, "semesterId", null, 19);
        support.lock(owner);
        if (next != null) {
            var target = get(owner, id(next));
            target.requireActive();
            if (target.isCurrent()) return new Me(Long.toString(owner), next);
        }
        jdbc.update("UPDATE semester SET is_current=0,revision=revision+1 WHERE current_owner=?", owner);
        if (next != null) {
            jdbc.update("UPDATE semester SET is_current=1,revision=revision+1 WHERE user_id=? AND id=?", owner, next);
        }
        return new Me(Long.toString(owner), next);
    }

    static LocalDate date(String text) {
        if (text == null || !text.matches("[1-9][0-9]{3}-[0-9]{2}-[0-9]{2}")) throw VALIDATION_ERROR.failure();
        try {
            return LocalDate.parse(text);
        } catch (DateTimeException invalid) {
            throw VALIDATION_ERROR.failure();
        }
    }

    private static List<Slot> template(JsonNode array) {
        if (array == null || !array.isArray() || array.isEmpty() || array.size() > 30) throw INVALID_SLOT.failure();
        var slots = new ArrayList<Slot>();
        String previous = "00:00";
        for (var node : array) {
            fields(node, "slotNo", "startsAt", "endsAt");
            int no = number(node, "slotNo", 0);
            String start = field(node, "startsAt", null, 5);
            String end = field(node, "endsAt", null, 5);
            String time = "(?:[01][0-9]|2[0-3]):[0-5][0-9]";
            if (no != slots.size() + 1 || start == null || end == null || !start.matches(time) || !end.matches(time)
                    || start.compareTo(previous) < 0 || end.compareTo(start) <= 0) throw INVALID_SLOT.failure();
            slots.add(new Slot(no, start, end));
            previous = end;
        }
        return slots;
    }

    private static Semester parse(JsonNode body, Semester old) {
        String name = field(body, "name", old.name(), 100);
        if (name == null) throw VALIDATION_ERROR.failure();
        LocalDate monday = body.has("firstMonday") ? date(field(body, "firstMonday", null, 10)) : old.firstMonday();
        if (monday == null || monday.getDayOfWeek() != DayOfWeek.MONDAY) throw INVALID_MONDAY.failure();
        int weeks = number(body, "totalWeeks", old.totalWeeks());
        if (weeks < 1 || weeks > 30 || monday.plusWeeks(weeks).getYear() > 9999) throw INVALID_WEEK.failure();
        var slots = body.has("slots") ? template(body.get("slots")) : old.slots();
        if (slots.isEmpty()) throw INVALID_SLOT.failure();
        return new Semester(old.id(), name, monday, weeks, slots, old.isCurrent(),
                archived(body, old.archived()), old.revision());
    }

    private void saveSlots(long owner, long id, List<Slot> slots) {
        // Keep referenced slot keys stable even when times change.
        jdbc.update("DELETE FROM lesson_slot WHERE user_id=? AND semester_id=? AND slot_no>?", owner, id, slots.size());
        jdbc.batchUpdate("""
                INSERT INTO lesson_slot(user_id,semester_id,slot_no,starts_at,ends_at) VALUES (?,?,?,?,?) AS incoming
                ON DUPLICATE KEY UPDATE starts_at=incoming.starts_at, ends_at=incoming.ends_at
                """, slots.stream().map(s -> new Object[]{owner, id, s.slotNo(), s.startsAt(), s.endsAt()}).toList());
    }

    public Created<Semester> create(long owner, String key, JsonNode body) {
        fields(body, "name", "firstMonday", "totalWeeks", "slots");
        var value = parse(body, new Semester(null, null, null, 0, List.of(), false, false, 0));
        return support.create(owner, "createSemester", key, value, () -> {
            long id = support.insert("INSERT INTO semester(user_id,name,first_monday,total_weeks) VALUES (?,?,?,?)",
                    owner, value.name(), value.firstMonday(), value.totalWeeks());
            saveSlots(owner, id, value.slots());
            return id;
        }, id -> get(owner, id));
    }

    public Semester update(long owner, long id, String tag, JsonNode body) {
        support.lock(owner);
        var old = get(owner, id);
        Revision.requireMatch(tag, old.revision());
        fields(body, "name", "firstMonday", "totalWeeks", "slots", "archived");
        var value = parse(body, old);
        if (jdbc.queryForObject("""
                SELECT EXISTS(SELECT 1 FROM schedule WHERE user_id=? AND semester_id=?
                    AND (end_week>? OR end_slot>?))
                """, Boolean.class, owner, id, value.totalWeeks(), value.slots().size())) throw SCHEDULE_IN_USE.failure();
        jdbc.update("""
                UPDATE semester SET name=?, first_monday=?, total_weeks=?, is_current=?, archived=?, revision=revision+1
                WHERE user_id=? AND id=?
                """, value.name(), value.firstMonday(), value.totalWeeks(), old.isCurrent() && !value.archived(),
                value.archived(), owner, id);
        if (body.has("slots")) saveSlots(owner, id, value.slots());
        return get(owner, id);
    }

    public Removal delete(long owner, long id, String tag) {
        support.lock(owner);
        Revision.requireMatch(tag, get(owner, id).revision());
        if (jdbc.queryForObject("SELECT EXISTS(SELECT 1 FROM course WHERE user_id=? AND semester_id=?)",
                Boolean.class, owner, id)) {
            jdbc.update("UPDATE semester SET is_current=0,archived=1,revision=revision+1 WHERE user_id=? AND id=?",
                    owner, id);
            return new Removal(true);
        }
        jdbc.update("DELETE FROM lesson_slot WHERE user_id=? AND semester_id=?", owner, id);
        jdbc.update("DELETE FROM semester WHERE user_id=? AND id=?", owner, id);
        return new Removal(false);
    }
}
