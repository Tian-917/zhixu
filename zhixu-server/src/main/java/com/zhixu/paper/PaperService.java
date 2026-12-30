package com.zhixu.paper;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

import com.zhixu.common.web.PageQuery;
import com.zhixu.common.web.Revision;
import com.zhixu.course.AcademicSupport;
import com.zhixu.course.CourseService;
import com.zhixu.question.Question;
import com.zhixu.question.QuestionStore;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;

import static com.zhixu.common.UtcTime.*;
import static com.zhixu.common.web.ApiError.*;
import static com.zhixu.course.AcademicSupport.*;

@Service
@Transactional
public class PaperService {
    public enum Status { DRAFT, ACTIVE, ARCHIVED }
    public record Paper(String id, String courseId, String title, Status status, String currentVersionId,
                        String draftVersionId, Instant archivedAt, Instant updatedAt, long revision) implements Resource {}
    record Version(String id, String paperId, int versionNo, String title, Instant publishedAt,
                   int questionCount, long revision) implements Resource {}
    record Detail(Version version, String instructions, List<Question> questions) {}
    record Tagged<T>(T body, long revision) {}

    private static final String PAPERS = """
            SELECT p.*, d.id draft_id FROM paper p LEFT JOIN paper_version d
              ON d.user_id=p.user_id AND d.paper_id=p.id AND d.draft_marker=1 WHERE p.user_id=?
            """;
    private static final String VERSIONS = """
            SELECT v.*, (SELECT COUNT(*) FROM question_version q WHERE q.user_id=v.user_id
              AND q.paper_id=v.paper_id AND q.paper_version_id=v.id) total
            FROM paper_version v WHERE v.user_id=? AND v.paper_id=?
            """;

    private final JdbcTemplate jdbc;
    private final AcademicSupport support;
    private final CourseService courses;
    private final QuestionStore questions;

    PaperService(JdbcTemplate jdbc, AcademicSupport support, CourseService courses, QuestionStore questions) {
        this.jdbc = jdbc;
        this.support = support;
        this.courses = courses;
        this.questions = questions;
    }

    private static Paper map(ResultSet r, int index) throws SQLException {
        var current = r.getString("current_version_id");
        var archived = instant(r, "archived_at");
        var status = archived != null ? Status.ARCHIVED : current == null ? Status.DRAFT : Status.ACTIVE;
        return new Paper(r.getString("id"), r.getString("course_id"), r.getString("title"), status, current,
                r.getString("draft_id"), archived, instant(r, "updated_at"), r.getLong("revision"));
    }

    private static Version version(ResultSet r, int index) throws SQLException {
        return new Version(r.getString("id"), r.getString("paper_id"), r.getInt("version_no"), r.getString("title"),
                instant(r, "published_at"), r.getInt("total"), r.getLong("revision"));
    }

    public Paper get(long owner, long paper) {
        return jdbc.query(PAPERS + " AND p.id=?", PaperService::map, owner, paper)
                .stream().findFirst().orElseThrow(NOT_FOUND::failure);
    }

    public PageQuery.Page<Paper> list(long owner, String course, Status status, PageQuery page) {
        var cursor = new Cursor(owner, "papers/" + course + "/" + status);
        var args = new ArrayList<Object>();
        args.add(owner);
        String sql = PAPERS;
        if (course != null) {
            courses.get(owner, id(course));
            sql += " AND p.course_id=?";
            args.add(id(course));
        }
        if (status != null) sql += switch (status) {
            case ACTIVE -> " AND p.archived_at IS NULL AND p.current_version_id IS NOT NULL";
            case DRAFT -> " AND p.archived_at IS NULL AND d.id IS NOT NULL";
            case ARCHIVED -> " AND p.archived_at IS NOT NULL";
        };
        if (page.cursor() != null) {
            var boundary = new ArrayList<>(args);
            boundary.add(cursor.decode(page.cursor()));
            var last = jdbc.query(sql + " AND p.id=?", PaperService::map, boundary.toArray())
                    .stream().findFirst().orElseThrow(INVALID_CURSOR::failure);
            sql += " AND (p.updated_at,p.id)<(?,?)";
            args.add(utc(last.updatedAt()));
            args.add(id(last.id()));
        }
        args.add(page.fetchSize());
        return page.page(jdbc.query(sql + " ORDER BY p.updated_at DESC,p.id DESC LIMIT ?", PaperService::map,
                args.toArray()), p -> cursor.encode(p.id()));
    }

    public PageQuery.Page<Version> versions(long owner, long paper, PageQuery page) {
        get(owner, paper);
        var cursor = new Cursor(owner, "versions/" + paper);
        long bound = page.cursor() == null ? Long.MAX_VALUE : cursor.decode(page.cursor());
        var rows = jdbc.query(VERSIONS + " AND v.version_no<? ORDER BY v.version_no DESC LIMIT ?",
                PaperService::version, owner, paper, bound, page.fetchSize());
        return page.page(rows, v -> cursor.encode(Integer.toString(v.versionNo())));
    }

    public Detail detail(long owner, long paper, long version) {
        var meta = jdbc.query(VERSIONS + " AND v.id=?", (r, i) ->
                new Detail(version(r, i), r.getString("instructions"), List.of()), owner, paper, version)
                .stream().findFirst().orElseThrow(NOT_FOUND::failure);
        return new Detail(meta.version(), meta.instructions(), questions.load(owner, paper, version));
    }

    public Tagged<Detail> draft(long owner, long paper) {
        var p = get(owner, paper);
        if (p.draftVersionId() == null) throw NOT_FOUND.failure();
        return new Tagged<>(detail(owner, paper, id(p.draftVersionId())), p.revision());
    }

    private static String title(JsonNode body) {
        var title = field(body, "title", null, 160);
        if (title == null) throw VALIDATION_ERROR.failure();
        return title;
    }

    private long newDraft(long owner, long paper, int number, String title, String instructions) {
        return support.insert("""
                INSERT INTO paper_version(user_id,paper_id,version_no,title,instructions) VALUES(?,?,?,?,?)
                """, owner, paper, number, title, instructions);
    }

    public Created<Paper> create(long owner, Long original, String key, JsonNode body) {
        if (original == null) fields(body, "courseId", "title");
        else fields(body, "courseId", "title", "versionId");
        var title = title(body);
        var course = field(body, "courseId", null, 19);
        var version = field(body, "versionId", null, 19);
        record Input(Long original, String course, String title, String version) {}
        return support.create(owner, original == null ? "createPaper" : "copyPaper", key,
                new Input(original, course, title, version), () -> {
            var source = original == null ? null : detail(owner, original, id(version));
            long destination = source != null && !body.has("courseId")
                    ? id(get(owner, original).courseId()) : id(course);
            support.requireActive(owner, destination, null);
            long paper = support.insert("INSERT INTO paper(user_id,course_id,title) VALUES(?,?,?)",
                    owner, destination, title);
            long draft = newDraft(owner, paper, 1, title, source == null ? null : source.instructions());
            if (source != null) questions.replaceDraft(owner, paper, draft, source.questions());
            return paper;
        }, paper -> get(owner, paper));
    }

    private Paper locked(long owner, long paper, String tag) {
        support.lock(owner);
        var p = jdbc.query(PAPERS + " AND p.id=? FOR UPDATE", PaperService::map, owner, paper)
                .stream().findFirst().orElseThrow(NOT_FOUND::failure);
        Revision.requireMatch(tag, p.revision());
        return p;
    }

    public void requireActive(long owner, Paper p) {
        if (p.archivedAt() != null) throw STATE_CONFLICT.failure();
        support.requireActive(owner, id(p.courseId()), null);
    }

    public Paper archive(long owner, long paper, String tag, JsonNode body) {
        var p = locked(owner, paper, tag);
        fields(body, "archived");
        if (!body.path("archived").isBoolean()) throw VALIDATION_ERROR.failure();
        boolean archive = body.get("archived").booleanValue();
        if (archive == (p.archivedAt() != null)) return p;
        if (!archive) support.requireActive(owner, id(p.courseId()), null);
        jdbc.update("""
                UPDATE paper SET archived_at=IF(?,UTC_TIMESTAMP(6),NULL),revision=revision+1 WHERE user_id=? AND id=?
                """, archive, owner, paper);
        return get(owner, paper);
    }

    public Tagged<Detail> save(long owner, long paper, String tag, JsonNode body) {
        var p = locked(owner, paper, tag);
        requireActive(owner, p);
        fields(body, "title", "instructions", "questions");
        var title = title(body);
        var instructions = field(body, "instructions", null, 10000);
        var items = Question.parse(body.get("questions"));
        long version;
        if (p.draftVersionId() == null) {
            int number = jdbc.queryForObject("""
                    SELECT COALESCE(MAX(version_no),0)+1 FROM paper_version WHERE user_id=? AND paper_id=?
                    """, Integer.class, owner, paper);
            version = newDraft(owner, paper, number, title, instructions);
        } else {
            version = id(p.draftVersionId());
            if (jdbc.update("""
                    UPDATE paper_version SET title=?,instructions=?,revision=revision+1
                    WHERE user_id=? AND paper_id=? AND id=? AND published_at IS NULL
                    """, title, instructions, owner, paper, version) != 1) throw VERSION_CONFLICT.failure();
        }
        questions.replaceDraft(owner, paper, version, items);
        jdbc.update("""
                UPDATE paper SET title=IF(current_version_id IS NULL,?,title),revision=revision+1 WHERE user_id=? AND id=?
                """, title, owner, paper);
        return new Tagged<>(detail(owner, paper, version), p.revision() + 1);
    }

    public Tagged<Version> publish(long owner, long paper, String key, String tag) {
        record Input(long paper, String tag) {}
        var result = support.create(owner, "publishPaper", key, new Input(paper, tag), () -> {
            var p = locked(owner, paper, tag);
            requireActive(owner, p);
            if (p.draftVersionId() == null) throw VERSION_CONFLICT.failure();
            long version = id(p.draftVersionId());
            var draft = detail(owner, paper, version);
            publishVersion(owner, paper, version, draft);
            return version;
        }, version -> jdbc.query(VERSIONS + " AND v.id=?", PaperService::version, owner, paper, version)
                .stream().findFirst().orElseThrow(NOT_FOUND::failure));
        return new Tagged<>(result.value(), get(owner, paper).revision());
    }

    public long importPaper(long owner, long course, String title, List<Question> items) {
        support.lock(owner);
        support.requireActive(owner, course, null);
        long paper = support.insert("INSERT INTO paper(user_id,course_id,title) VALUES(?,?,?)", owner, course, title);
        long version = newDraft(owner, paper, 1, title, null);
        questions.replaceDraft(owner, paper, version, items);
        publishVersion(owner, paper, version, detail(owner, paper, version));
        return paper;
    }

    private void publishVersion(long owner, long paper, long version, Detail draft) {
        if (draft.questions().isEmpty() || draft.questions().size() > 500) throw INVALID_CONTENT.failure();
        int position = 0;
        for (var q : draft.questions()) q.validate(++position);
        if (jdbc.update("""
                UPDATE paper_version SET published_at=UTC_TIMESTAMP(6),revision=revision+1
                WHERE user_id=? AND paper_id=? AND id=? AND published_at IS NULL
                """, owner, paper, version) != 1) throw VERSION_CONFLICT.failure();
        jdbc.update("""
                UPDATE paper SET title=?,current_version_id=?,revision=revision+1 WHERE user_id=? AND id=?
                """, draft.version().title(), version, owner, paper);
    }
}
