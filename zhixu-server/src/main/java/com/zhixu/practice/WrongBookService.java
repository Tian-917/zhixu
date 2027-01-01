package com.zhixu.practice;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Set;

import com.zhixu.common.web.PageQuery;
import com.zhixu.common.web.Revision;
import com.zhixu.course.AcademicSupport;
import com.zhixu.course.CourseService;
import com.zhixu.paper.PaperService;
import com.zhixu.question.Question;
import com.zhixu.question.QuestionStore;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import static com.zhixu.common.UtcTime.*;
import static com.zhixu.common.web.ApiError.*;
import static com.zhixu.course.AcademicSupport.*;

@Service
@Transactional
public class WrongBookService {
    enum Status { LEARNING, MASTERED }
    enum Sort { FREQUENCY, RECENT }
    enum Type { SINGLE, MULTIPLE, TRUE_FALSE, FILL, SHORT, CALCULATION, ESSAY }
    record Entry(String id, String courseId, String courseName, String paperId, String paperTitle,
                 String paperVersionId, int versionNo, boolean historical, boolean archived,
                 String questionVersionId, String type, String stem, int count, Instant lastWrongAt,
                 Status status, String note, long revision) implements Resource {}
    public record Summary(int learning, int mastered) {}
    record Detail(Entry wrongItem, Question question) {}
    record Attempt(String practiceId, String practiceItemId, Instant submittedAt,
                   JsonNode answer, GradingService.Grade grade) {}

    private static final String SELECT = """
            SELECT w.*,q.stem,c.name,v.title,v.version_no,v.id<>p.current_version_id historical,
              (p.archived_at IS NOT NULL OR c.archived_at IS NOT NULL OR s.archived) archived
            FROM wrong_item w
            JOIN question_version q ON q.user_id=w.user_id AND q.id=w.question_version_id
            JOIN paper_version v ON v.user_id=w.user_id AND v.id=w.paper_version_id
            JOIN paper p ON p.user_id=w.user_id AND p.id=w.paper_id
            JOIN course c ON c.user_id=w.user_id AND c.id=w.course_id
            JOIN semester s ON s.user_id=c.user_id AND s.id=c.semester_id
            WHERE w.user_id=?
            """;

    private final JdbcTemplate jdbc;
    private final AcademicSupport support;
    private final CourseService courses;
    private final PaperService papers;
    private final QuestionStore questions;
    private final WrongOccurrences occurrences;
    private final JsonMapper json;

    WrongBookService(JdbcTemplate jdbc, AcademicSupport support, CourseService courses, PaperService papers,
                     QuestionStore questions, WrongOccurrences occurrences, JsonMapper json) {
        this.jdbc = jdbc;
        this.support = support;
        this.courses = courses;
        this.papers = papers;
        this.questions = questions;
        this.occurrences = occurrences;
        this.json = json;
    }

    private static Entry map(ResultSet r, int index) throws SQLException {
        return new Entry(r.getString("id"), r.getString("course_id"), r.getString("name"),
                r.getString("paper_id"), r.getString("title"), r.getString("paper_version_id"),
                r.getInt("version_no"), r.getBoolean("historical"), r.getBoolean("archived"),
                r.getString("question_version_id"), r.getString("question_type"), r.getString("stem"),
                r.getInt("wrong_count"), instant(r, "last_wrong_at"), Status.valueOf(r.getString("status")),
                r.getString("note"), r.getLong("revision"));
    }

    private String scope(long owner, String course, String paper, List<Object> args) {
        args.add(owner);
        String sql = "";
        if (course != null) {
            courses.get(owner, id(course));
            sql += " AND w.course_id=?";
            args.add(id(course));
        }
        if (paper != null) {
            papers.get(owner, id(paper));
            sql += " AND w.paper_id=?";
            args.add(id(paper));
        }
        return sql;
    }

    public Summary summary(long owner, String course, String paper) {
        var args = new ArrayList<>();
        return jdbc.queryForObject("""
                SELECT SUM(status='LEARNING'),SUM(status='MASTERED') FROM wrong_item w WHERE w.user_id=?
                """ + scope(owner, course, paper, args), (r, i) -> new Summary(r.getInt(1), r.getInt(2)), args.toArray());
    }

    public PageQuery.Page<Entry> list(long owner, String course, String paper, Type type,
                                      Status status, Sort sort, PageQuery page) {
        var cursor = new Cursor(owner, "wrong/" + course + "/" + paper + "/" + type + "/" + status + "/" + sort);
        var args = new ArrayList<>();
        String sql = SELECT + scope(owner, course, paper, args);
        if (type != null) {
            sql += " AND w.question_type=?";
            args.add(type.name());
        }
        if (status != null) {
            sql += " AND w.status=?";
            args.add(status.name());
        }
        boolean frequency = sort == Sort.FREQUENCY;
        if (page.cursor() != null) {
            var boundary = new ArrayList<>(args);
            boundary.add(cursor.decode(page.cursor()));
            var last = jdbc.query(sql + " AND w.id=?", WrongBookService::map, boundary.toArray())
                    .stream().findFirst().orElseThrow(INVALID_CURSOR::failure);
            if (frequency) {
                sql += " AND (w.wrong_count,w.last_wrong_at,w.id)<(?,?,?)";
                args.add(last.count());
            } else sql += " AND (w.last_wrong_at,w.id)<(?,?)";
            args.add(utc(last.lastWrongAt()));
            args.add(id(last.id()));
        }
        sql += " ORDER BY " + (frequency ? "w.wrong_count DESC," : "") + "w.last_wrong_at DESC,w.id DESC LIMIT ?";
        args.add(page.fetchSize());
        return page.page(jdbc.query(sql, WrongBookService::map, args.toArray()), w -> cursor.encode(w.id()));
    }

    private Entry get(long owner, long wrong) {
        return jdbc.query(SELECT + " AND w.id=?", WrongBookService::map, owner, wrong)
                .stream().findFirst().orElseThrow(NOT_FOUND::failure);
    }

    public Detail detail(long owner, long wrong) {
        var entry = get(owner, wrong);
        return new Detail(entry, questions.forAnswer(owner, id(entry.questionVersionId())));
    }

    public PageQuery.Page<Attempt> attempts(long owner, long wrong, PageQuery page) {
        var entry = get(owner, wrong);
        var cursor = new Cursor(owner, "attempts/" + wrong);
        var args = new ArrayList<Object>();
        args.add(owner);
        args.add(id(entry.questionVersionId()));
        String sql = """
                SELECT g.*,s.submitted_at,a.payload FROM practice_item i
                JOIN submission s ON s.user_id=i.user_id AND s.practice_id=i.practice_id
                JOIN grade g ON g.user_id=i.user_id AND g.practice_id=i.practice_id AND g.practice_item_id=i.id
                LEFT JOIN answer a ON a.user_id=i.user_id AND a.practice_id=i.practice_id AND a.practice_item_id=i.id
                WHERE i.user_id=? AND i.question_version_id=?
                """;
        if (page.cursor() != null) {
            sql += " AND i.id<?";
            args.add(cursor.decode(page.cursor()));
        }
        args.add(page.fetchSize());
        return page.page(jdbc.query(sql + " ORDER BY i.id DESC LIMIT ?", (r, i) -> {
            var grade = GradingService.grade(r, i);
            var answer = r.getString("payload");
            return new Attempt(r.getString("practice_id"), grade.practiceItemId(), instant(r, "submitted_at"),
                    answer == null ? null : json.readTree(answer), grade);
        }, args.toArray()), a -> cursor.encode(a.practiceItemId()));
    }

    public Entry update(long owner, long wrong, String match, JsonNode body) {
        support.lock(owner);
        var entry = get(owner, wrong);
        Revision.requireMatch(match, entry.revision());
        fields(body, "note", "status");
        String note = field(body, "note", entry.note(), 10000);
        String status = field(body, "status", entry.status().name(), 12);
        if (status == null || !Set.of("LEARNING", "MASTERED").contains(status)) throw VALIDATION_ERROR.failure();
        if (Objects.equals(note, entry.note()) && status.equals(entry.status().name())) return entry;
        jdbc.update("UPDATE wrong_item SET note=?,status=?,revision=revision+1 WHERE user_id=? AND id=?",
                note, status, owner, wrong);
        return get(owner, wrong);
    }

    public void remove(long owner, long wrong, String match) {
        support.lock(owner);
        Revision.requireMatch(match, get(owner, wrong).revision());
        occurrences.discard(owner, wrong);
    }
}
