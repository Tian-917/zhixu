package com.zhixu.practice;

import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.Objects;
import java.util.function.Function;
import java.util.stream.Collectors;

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
public class PracticeService {
    public enum Status { IN_PROGRESS, SUBMITTED }
    public record Practice(String id, String courseId, String paperId, String paperVersionId, String paperTitle,
                    String mode, Status status, int currentPosition, int itemCount, int answeredCount,
                    long revision, Instant updatedAt) implements Resource {}
    // This projection deliberately has no reference answer, source, rule or explanation.
    record Item(String id, int position, String type, String stem, BigDecimal maxScore, List<Question.Option> options,
                boolean selfReview, JsonNode answer, long answerRevision) {}
    record Detail(Practice practice, List<Item> items) {}
    record Snapshot(Item item, Question question) {}
    record Saved(String itemId, JsonNode answer, long answerRevision, long practiceRevision) {}

    private static final String SELECT = """
            SELECT p.*,v.title,
              (SELECT COUNT(*) FROM practice_item i WHERE i.user_id=p.user_id AND i.practice_id=p.id) total,
              (SELECT COUNT(*) FROM answer a WHERE a.user_id=p.user_id AND a.practice_id=p.id
                AND a.payload IS NOT NULL) answered
            FROM practice p JOIN paper_version v ON v.user_id=p.user_id AND v.paper_id=p.paper_id
              AND v.id=p.paper_version_id WHERE p.user_id=?
            """;
    private final JdbcTemplate jdbc;
    private final AcademicSupport support;
    private final CourseService courses;
    private final PaperService papers;
    private final QuestionStore questions;
    private final JsonMapper json;

    PracticeService(JdbcTemplate jdbc, AcademicSupport support, CourseService courses, PaperService papers,
                    QuestionStore questions, JsonMapper json) {
        this.jdbc = jdbc;
        this.support = support;
        this.courses = courses;
        this.papers = papers;
        this.questions = questions;
        this.json = json;
    }

    private static Practice map(ResultSet r, int index) throws SQLException {
        return new Practice(r.getString("id"), r.getString("course_id"), r.getString("paper_id"),
                r.getString("paper_version_id"), r.getString("title"), r.getString("mode"),
                Status.valueOf(r.getString("status")), r.getInt("current_position"), r.getInt("total"),
                r.getInt("answered"), r.getLong("revision"), instant(r, "updated_at"));
    }

    public Practice resume(long owner) {
        return jdbc.query(SELECT + """
                 AND p.status='IN_PROGRESS' AND EXISTS (
                   SELECT 1 FROM course c JOIN semester s ON s.current_owner=c.user_id AND s.id=c.semester_id
                   WHERE c.user_id=p.user_id AND c.id=p.course_id AND c.archived_at IS NULL)
                 ORDER BY p.updated_at DESC,p.id DESC LIMIT 1
                """, PracticeService::map, owner).stream().findFirst().orElse(null);
    }

    // Rank only lightweight practice keys. Resolve item counts for the winning rows.
    public List<Practice> progress(long owner, String course, String paper, boolean currentTerm) {
        // Statistics has already checked the selected paper belongs to the course.
        if (paper != null && !currentTerm) {
            return jdbc.query(SELECT + """
                     AND p.paper_id=? AND p.mode<>'WRONG_RETRY'
                     ORDER BY p.updated_at DESC,p.id DESC LIMIT 1
                    """, PracticeService::map, owner, id(paper));
        }
        var args = new ArrayList<Object>();
        args.add(owner);
        args.add(owner);
        String scope = "";
        if (course != null) { scope += " AND x.course_id=?"; args.add(id(course)); }
        if (paper != null) { scope += " AND x.paper_id=?"; args.add(id(paper)); }
        if (currentTerm) scope += """
                 AND EXISTS (SELECT 1 FROM course c JOIN semester s ON s.current_owner=c.user_id AND s.id=c.semester_id
                    WHERE c.user_id=x.user_id AND c.id=x.course_id AND c.archived_at IS NULL)
                """;
        return jdbc.query(SELECT + """
                 AND p.id IN (SELECT ranked.id FROM (
                    SELECT x.id,ROW_NUMBER() OVER (PARTITION BY x.paper_id ORDER BY x.updated_at DESC,x.id DESC) AS rn
                    FROM practice x WHERE x.user_id=? AND x.mode<>'WRONG_RETRY'
                """ + scope + ") ranked WHERE ranked.rn=1) ORDER BY p.updated_at DESC,p.id DESC"
                + (currentTerm ? " LIMIT 3" : ""), PracticeService::map, args.toArray());
    }

    public PageQuery.Page<Practice> list(long owner, String course, String paper, Status status, PageQuery page) {
        var cursor = new Cursor(owner, "practices/" + course + "/" + paper + "/" + status);
        var args = new ArrayList<Object>();
        args.add(owner);
        String sql = SELECT;
        if (course != null) {
            courses.get(owner, id(course));
            sql += " AND p.course_id=?";
            args.add(id(course));
        }
        if (paper != null) {
            papers.get(owner, id(paper));
            sql += " AND p.paper_id=?";
            args.add(id(paper));
        }
        if (status != null) {
            sql += " AND p.status=?";
            args.add(status.name());
        }
        if (page.cursor() != null) {
            var boundary = new ArrayList<>(args);
            boundary.add(cursor.decode(page.cursor()));
            var last = jdbc.query(sql + " AND p.id=?", PracticeService::map, boundary.toArray())
                    .stream().findFirst().orElseThrow(INVALID_CURSOR::failure);
            sql += " AND (p.updated_at,p.id)<(?,?)";
            args.add(utc(last.updatedAt()));
            args.add(id(last.id()));
        }
        args.add(page.fetchSize());
        return page.page(jdbc.query(sql + " ORDER BY p.updated_at DESC,p.id DESC LIMIT ?", PracticeService::map,
                args.toArray()), p -> cursor.encode(p.id()));
    }

    public Created<Practice> start(long owner, String key, JsonNode body) {
        String mode = field(body, "mode", null, 16);
        if ("WRONG_RETRY".equals(mode)) {
            fields(body, "mode", "wrongItemId");
            long wrong = id(field(body, "wrongItemId", null, 19));
            // Resolve only inside the creation lock. A replay still works after removal.
            return support.create(owner, "startPractice", key, List.of(mode, wrong), () -> {
                record Target(long paper, long version, long question) {}
                var target = jdbc.query("""
                        SELECT paper_id,paper_version_id,question_version_id FROM wrong_item
                        WHERE user_id=? AND id=?
                        """, (r, i) -> new Target(r.getLong(1), r.getLong(2), r.getLong(3)), owner, wrong)
                        .stream().findFirst().orElseThrow(NOT_FOUND::failure);
                return createRun(owner, target.paper(), mode, null, target.version(), target.question(), wrong);
            }, practice -> get(owner, practice));
        }
        boolean filter = "BY_TYPE".equals(mode);
        if (filter) fields(body, "mode", "paperId", "type");
        else fields(body, "mode", "paperId");
        if (mode == null || !Set.of("ORDERED", "RANDOM", "BY_TYPE").contains(mode)) throw INVALID_CONTENT.failure();
        String type = field(body, "type", null, 16);
        if (filter && type == null) throw VALIDATION_ERROR.failure();
        long paper = id(field(body, "paperId", null, 19));
        var input = filter ? List.of(mode, paper, type) : List.of(mode, paper);
        return support.create(owner, "startPractice", key, input,
                () -> createRun(owner, paper, mode, type, null, null, null), practice -> get(owner, practice));
    }

    private long createRun(long owner, long paper, String mode, String type, Long pinnedVersion, Long question, Long wrong) {
        var p = papers.get(owner, paper);
        papers.requireActive(owner, p);
        if (p.currentVersionId() == null) throw STATE_CONFLICT.failure();
        long version = pinnedVersion == null ? id(p.currentVersionId()) : pinnedVersion;
        long practice = support.insert("""
                INSERT INTO practice(user_id,course_id,paper_id,paper_version_id,mode,source_wrong_id) VALUES(?,?,?,?,?,?)
                """, owner, id(p.courseId()), paper, version, mode, wrong);
        // Window numbers are persisted once, including after filtering non-adjacent questions.
        String order = "RANDOM".equals(mode) ? "RAND(), q.id" : "q.position";
        if (jdbc.update("""
                INSERT INTO practice_item(user_id,practice_id,paper_id,paper_version_id,question_version_id,position)
                SELECT q.user_id,?,q.paper_id,q.paper_version_id,q.id,ROW_NUMBER() OVER (ORDER BY %s)
                FROM question_version q
                JOIN paper_version v ON v.user_id=q.user_id AND v.paper_id=q.paper_id AND v.id=q.paper_version_id
                WHERE q.user_id=? AND q.paper_id=? AND q.paper_version_id=? AND v.published_at IS NOT NULL
                  AND (? IS NULL OR q.question_type=?) AND (? IS NULL OR q.id=?)
                """.formatted(order), practice, owner, paper, version, type, type, question, question) == 0) throw INVALID_CONTENT.failure();
        return practice;
    }

    Practice get(long owner, long practice) {
        return jdbc.query(SELECT + " AND p.id=?", PracticeService::map, owner, practice)
                .stream().findFirst().orElseThrow(NOT_FOUND::failure);
    }

    public Detail detail(long owner, long practice) {
        var p = get(owner, practice);
        return new Detail(p, snapshots(owner, p).stream().map(Snapshot::item).toList());
    }

    List<Snapshot> snapshots(long owner, Practice p) {
        var byId = questions.load(owner, id(p.paperId()), id(p.paperVersionId())).stream()
                .collect(Collectors.toMap(Question::id, Function.identity()));
        return jdbc.query("""
                SELECT i.*,a.payload,a.revision FROM practice_item i LEFT JOIN answer a
                  ON a.user_id=i.user_id AND a.practice_id=i.practice_id AND a.practice_item_id=i.id
                WHERE i.user_id=? AND i.practice_id=? ORDER BY i.position
                """, (r, i) -> {
            var q = byId.get(r.getString("question_version_id"));
            var payload = r.getString("payload");
            var item = new Item(r.getString("id"), r.getInt("position"), q.type(), q.stem(), q.maxScore(), q.options(),
                    q.needsSelfReview(), payload == null ? null : json.readTree(payload), r.getLong("revision"));
            return new Snapshot(item, q);
        }, owner, id(p.id()));
    }

    public Practice position(long owner, long practice, String match, JsonNode body) {
        support.lock(owner);
        var p = get(owner, practice);
        if (p.status() != Status.IN_PROGRESS) throw STATE_CONFLICT.failure();
        Revision.requireMatch(match, p.revision());
        fields(body, "position");
        var value = body.path("position");
        if (!value.isIntegralNumber() || !value.canConvertToInt()
                || value.intValue() < 1 || value.intValue() > p.itemCount()) throw INVALID_CONTENT.failure();
        if (value.intValue() == p.currentPosition()) return p;
        jdbc.update("UPDATE practice SET current_position=?,revision=revision+1 WHERE user_id=? AND id=?",
                value.intValue(), owner, practice);
        return get(owner, practice);
    }

    public Saved save(long owner, long practice, long item, JsonNode body) {
        support.lock(owner);
        var p = get(owner, practice);
        if (p.status() != Status.IN_PROGRESS) throw STATE_CONFLICT.failure();
        fields(body, "expectedRevision", "answer");
        var expected = body.path("expectedRevision");
        if (!expected.isIntegralNumber() || !expected.canConvertToLong() || expected.longValue() < 0
                || expected.longValue() > 4294967295L || !body.has("answer")) throw VALIDATION_ERROR.failure();
        var value = body.get("answer").isNull() ? null : body.get("answer");
        record Previous(long question, JsonNode answer, long revision) {}
        var old = jdbc.query("""
                SELECT i.question_version_id,a.payload,a.revision FROM practice_item i LEFT JOIN answer a
                  ON a.user_id=i.user_id AND a.practice_id=i.practice_id AND a.practice_item_id=i.id
                WHERE i.user_id=? AND i.practice_id=? AND i.id=?
                """, (r, i) -> new Previous(r.getLong(1), r.getString(2) == null ? null : json.readTree(r.getString(2)),
                r.getLong(3)), owner, practice, item).stream().findFirst().orElseThrow(NOT_FOUND::failure);
        if (old.revision() > 0 && Objects.equals(old.answer(), value) && expected.longValue() <= old.revision())
            return new Saved(Long.toString(item), value, old.revision(), p.revision());
        if (expected.longValue() != old.revision()) throw ANSWER_VERSION_CONFLICT.failure();
        if (value != null) questions.forAnswer(owner, old.question()).validateAnswer(value);
        jdbc.update("""
                INSERT INTO answer(user_id,practice_id,practice_item_id,payload,revision) VALUES(?,?,?,?,1) AS incoming
                ON DUPLICATE KEY UPDATE payload=incoming.payload,revision=answer.revision+1
                """, owner, practice, item, value == null ? null : json.writeValueAsString(value));
        jdbc.update("UPDATE practice SET revision=revision+1 WHERE user_id=? AND id=?", owner, practice);
        return new Saved(Long.toString(item), value, old.revision() + 1, p.revision() + 1);
    }
}
