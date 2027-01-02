package com.zhixu.parser;

import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import com.zhixu.common.web.PageQuery;
import com.zhixu.common.web.Revision;
import com.zhixu.course.AcademicSupport;
import com.zhixu.course.CourseService;
import com.zhixu.file.FileCleanup;
import com.zhixu.paper.PaperService;
import com.zhixu.privacy.ImportRemoval;
import com.zhixu.question.Question;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

import static com.zhixu.common.UtcTime.instant;
import static com.zhixu.common.web.ApiError.*;
import static com.zhixu.course.AcademicSupport.*;

@Service
@Transactional
public class DraftService {
    enum Status { REVIEW, CONFIRMED }
    record Summary(String id, String courseId, String parseJobId, String sourceType, String title,
                   String status, long revision, String paperId, Instant expiresAt) {}
    record Draft(String id, String courseId, String parseJobId, String sourceType, String title, String status,
                 long revision, String paperId, Instant expiresAt, String sourceExcerpt, JsonNode candidates)
            implements Resource {}
    record Confirmation(String draftId, String paperId, String paperVersionId) {}

    private final JdbcTemplate jdbc;
    private final AcademicSupport support;
    private final CourseService courses;
    private final PaperService papers;
    private final JsonMapper json;
    private final FileCleanup files;

    DraftService(JdbcTemplate jdbc, AcademicSupport support, CourseService courses, PaperService papers, JsonMapper json, FileCleanup files) {
        this.files = files;
        this.jdbc = jdbc;
        this.support = support;
        this.courses = courses;
        this.papers = papers;
        this.json = json;
    }

    public PageQuery.Page<Summary> list(long owner, String course, Status status, PageQuery page) {
        var cursor = new Cursor(owner, "drafts/" + course + "/" + status);
        var args = new ArrayList<Object>();
        args.add(owner);
        String sql = """
                SELECT id,course_id,parse_job_id,source_type,title,status,revision,paper_id,expires_at FROM import_draft
                WHERE user_id=? AND status<>'REMOVED'
                  AND (expires_at IS NULL OR expires_at>UTC_TIMESTAMP(6))
                """;
        if (course != null) {
            courses.get(owner, id(course));
            sql += " AND course_id=?";
            args.add(id(course));
        }
        if (status != null) {
            sql += " AND status=?";
            args.add(status.name());
        }
        if (page.cursor() != null) {
            sql += " AND id<?";
            args.add(cursor.decode(page.cursor()));
        }
        args.add(page.fetchSize());
        return page.page(jdbc.query(sql + " ORDER BY id DESC LIMIT ?", (r, i) ->
                new Summary(r.getString("id"), r.getString("course_id"), r.getString("parse_job_id"), r.getString("source_type"),
                        r.getString("title"), r.getString("status"), r.getLong("revision"), r.getString("paper_id"),
                        instant(r, "expires_at")), args.toArray()), item -> cursor.encode(item.id()));
    }

    public Created<Draft> preview(long owner, String key, JsonNode body) {
        fields(body, "courseId", "title", "text");
        long course = id(field(body, "courseId", null, 19));
        var title = field(body, "title", null, 160);
        var text = field(body, "text", null, 200000);
        if (title == null || text == null) throw VALIDATION_ERROR.failure();
        return support.create(owner, "previewTextImport", key, List.of(course, title, text), () -> {
            support.requireActive(owner, course, null);
            var candidates = TextParser.parse(text);
            return support.insert("""
                    INSERT INTO import_draft(user_id,course_id,source_type,title,source_excerpt,candidates,expires_at)
                    VALUES(?,?,'TEXT',?,?,?,UTC_TIMESTAMP(6)+INTERVAL 1 DAY)
                    """, owner, course, title, text, json.writeValueAsString(candidates));
        }, draft -> get(owner, draft));
    }

    public Draft get(long owner, long draft) {
        return read(owner, draft, false);
    }

    private Draft read(long owner, long draft, boolean lock) {
        if (lock) support.lock(owner);
        return jdbc.query("""
                SELECT *, expires_at<=UTC_TIMESTAMP(6) expired FROM import_draft
                WHERE user_id=? AND id=?
                """ + (lock ? " FOR UPDATE" : ""), (r, i) -> {
            if (r.getBoolean("expired") || "REMOVED".equals(r.getString("status"))) throw RESOURCE_GONE.failure();
            var rows = r.getString("candidates");
            return new Draft(r.getString("id"), r.getString("course_id"), r.getString("parse_job_id"), r.getString("source_type"),
                    r.getString("title"), r.getString("status"), r.getLong("revision"), r.getString("paper_id"),
                    instant(r, "expires_at"), r.getString("source_excerpt"),
                    rows == null ? json.createArrayNode() : json.readTree(rows));
        }, owner, draft).stream().findFirst().orElseThrow(NOT_FOUND::failure);
    }

    private Draft editable(long owner, long id, String tag) {
        var draft = read(owner, id, true);
        if (draft.paperId() != null) throw DRAFT_CONFIRMED.failure();
        Revision.requireMatch(tag, draft.revision());
        return draft;
    }

    public Draft save(long owner, long draft, String tag, JsonNode body) {
        var current = editable(owner, draft, tag);
        fields(body, "title", "candidates");
        var title = field(body, "title", current.title(), 160);
        if (title == null) throw VALIDATION_ERROR.failure();
        var rows = body.has("candidates") ? body.get("candidates") : current.candidates();
        validate(rows, current, false);
        jdbc.update("""
                UPDATE import_draft SET title=?,candidates=?,revision=revision+1 WHERE user_id=? AND id=?
                """, title, json.writeValueAsString(rows), owner, draft);
        return get(owner, draft);
    }

    private static void location(JsonNode source, int lines, String kind) {
        if (kind.equals("TEXT")) fields(source, "kind", "section", "originalNumber", "firstLine", "lastLine");
        else {
            String unit = kind.equals("PDF") ? "Page" : "Paragraph";
            fields(source, "kind", "section", "originalNumber", "firstLine", "lastLine", "first" + unit, "last" + unit);
            bounds(source, unit, kind.equals("PDF") ? 30 : 200000);
        }
        if (!source.path("kind").asString("").equals(kind) || !source.has("section") || !source.has("originalNumber"))
            throw INVALID_CONTENT.failure();
        field(source, "section", null, 160);
        field(source, "originalNumber", null, 60);
        bounds(source, "Line", lines);
    }

    private static void bounds(JsonNode source, String unit, int lines) {
        int min = 1;
        for (String bound : List.of("first" + unit, "last" + unit)) {
            var n = source.path(bound);
            if (!n.isIntegralNumber() || !n.canConvertToInt() || n.intValue() < min || n.intValue() > lines)
                throw INVALID_CONTENT.failure();
            min = n.intValue();
        }
    }

    // A non-question fragment may remain in the draft. Only reviewed questions can enter the paper.
    private List<Question> validate(JsonNode rows, Draft draft, boolean confirming) {
        String text = draft.sourceExcerpt();
        String kind = draft.parseJobId() == null ? "TEXT" : jdbc.queryForObject("""
                SELECT f.media_type FROM parse_job j JOIN stored_file f ON f.id=j.file_id WHERE j.id=?
                """, String.class, id(draft.parseJobId()));
        if (!rows.isArray() || rows.size() > 500) throw INVALID_CONTENT.failure();
        int lines = text.split("\\R", -1).length;
        var keys = new HashSet<String>();
        var items = json.createArrayNode();
        for (var row : rows) {
            fields(row, "key", "question", "source", "answerSource", "status", "issues");
            var key = field(row, "key", null, 32);
            var state = row.path("status").asString("");
            var issues = row.path("issues");
            if (key == null || !key.matches("[A-Za-z0-9_-]+") || !keys.add(key)
                    || !Set.of("READY", "REVIEW", "EXCLUDED").contains(state)
                    || !issues.isArray() || issues.size() > 50 || !row.has("question") || !row.has("answerSource"))
                throw INVALID_CONTENT.failure();
            for (var issue : issues)
                if (!issue.isString() || issue.asString().isBlank() || issue.asString().length() > 64)
                    throw INVALID_CONTENT.failure();
            var source = row.path("source");
            var answer = row.get("answerSource");
            location(source, lines, kind);
            if (!answer.isNull()) {
                location(answer, lines, kind);
                if (!source.get("originalNumber").equals(answer.get("originalNumber"))
                        || !source.get("section").equals(answer.get("section"))) throw INVALID_CONTENT.failure();
            }
            var q = row.get("question");
            if (state.equals("READY") && (q.isNull() || !issues.isEmpty())
                    || confirming && state.equals("REVIEW")) throw INVALID_CONTENT.failure();
            if (q.isNull()) continue;
            if (!q.isObject()) throw INVALID_CONTENT.failure();
            var item = ((ObjectNode) q).deepCopy();
            if (item.has("position")) {
                var position = item.get("position");
                if (!position.isIntegralNumber() || !position.canConvertToInt() || position.intValue() < 1
                        || position.intValue() > 500) throw INVALID_CONTENT.failure();
                item.remove("position");
            }
            var range = ((ObjectNode) source).deepCopy();
            if (!answer.isNull()) {
                range.set("firstAnswerLine", answer.get("firstLine"));
                range.set("lastAnswerLine", answer.get("lastLine"));
            }
            item.set("source", range);
            if (state.equals("READY")) items.add(item);
            else if (!confirming) Question.parse(json.createArrayNode().add(item));
        }
        if (confirming && items.isEmpty()) throw INVALID_CONTENT.failure();
        return Question.parse(items);
    }

    public void remove(long owner, long draft, String tag) {
        var current = editable(owner, draft, tag);
        if (current.parseJobId() != null) {
            files.closeReview(owner, id(current.parseJobId()), false);
            return;
        }
        ImportRemoval.record(jdbc, owner, "DRAFT", draft);
        jdbc.update("""
                UPDATE import_draft SET status='REMOVED',title='removed',source_excerpt=NULL,candidates=NULL,expires_at=NULL,
                    revision=revision+1 WHERE user_id=? AND id=?
                """, owner, draft);
    }

    public Confirmation confirm(long owner, long draft, String tag) {
        var current = read(owner, draft, true);
        String paper = current.paperId();
        // A lost response may be retried with the old ETag even after a later paper revision.
        if (paper == null) {
            Revision.requireMatch(tag, current.revision());
            var items = validate(current.candidates(), current, true);
            paper = Long.toString(papers.importPaper(owner, id(current.courseId()), current.title(), items));
            if (jdbc.update("""
                    UPDATE import_draft SET status='CONFIRMED',paper_id=?,source_excerpt=NULL,candidates=NULL,
                        expires_at=NULL,revision=revision+1 WHERE user_id=? AND id=? AND status='REVIEW'
                    """, paper, owner, draft) != 1) throw VERSION_CONFLICT.failure();
            if (current.parseJobId() != null) files.closeReview(owner, id(current.parseJobId()), true);
            else ImportRemoval.record(jdbc, owner, "DRAFT", draft);
        }
        String version = jdbc.queryForObject("""
                SELECT id FROM paper_version WHERE user_id=? AND paper_id=? AND version_no=1 AND published_at IS NOT NULL
                """, String.class, owner, id(paper));
        return new Confirmation(current.id(), paper, version);
    }
}
