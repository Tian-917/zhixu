package com.zhixu.practice;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

import com.zhixu.common.IdempotentCreation;
import com.zhixu.common.web.Revision;
import com.zhixu.course.AcademicSupport;
import com.zhixu.practice.PracticeService.*;
import com.zhixu.question.Question;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;

import static com.zhixu.common.UtcTime.*;
import static com.zhixu.common.web.ApiError.*;
import static com.zhixu.course.AcademicSupport.*;

@Service
@Transactional
public class GradingService {
    record Submission(String id, String practiceId, Instant submittedAt) {}
    enum State { AUTO, UNANSWERED, PENDING_SELF, SELF }
    record Mark(State status, BigDecimal score) {}
    record Grade(String id, String practiceItemId, State status, BigDecimal score, long revision) implements Resource {}
    record ResultItem(Item item, Grade grade, JsonNode referenceAnswer, String explanation, String wrongItemId) {}
    record Match(String id, String title, long revision) {}
    record Result(Submission submission, Practice practice, BigDecimal gradedScore, BigDecimal gradedMaxScore,
                  int gradedItems, int fullScoreItems, BigDecimal correctRate, int wrongItems, int pendingSelfCount,
                  int unansweredCount, List<ResultItem> items, List<String> matchingTodoIds, List<Match> matchingTodos) {}

    private final JdbcTemplate jdbc;
    private final AcademicSupport support;
    private final IdempotentCreation creation;
    private final PracticeService practices;
    private final WrongOccurrences wrong;

    GradingService(JdbcTemplate jdbc, AcademicSupport support, IdempotentCreation creation,
                   PracticeService practices, WrongOccurrences wrong) {
        this.jdbc = jdbc;
        this.support = support;
        this.creation = creation;
        this.practices = practices;
        this.wrong = wrong;
    }

    private Optional<Submission> receipt(long owner, long practice) {
        return jdbc.query("SELECT * FROM submission WHERE user_id=? AND practice_id=?",
                (r, i) -> new Submission(r.getString("id"), r.getString("practice_id"), instant(r, "submitted_at")),
                owner, practice).stream().findFirst();
    }

    public Submission submit(long owner, long practice, String key, JsonNode body) {
        // Take the same first lock as answer/position writes, before any snapshot read.
        support.lock(owner);
        var existing = receipt(owner, practice);
        if (existing.isPresent()) return existing.get();
        var p = practices.get(owner, practice);
        fields(body, "expectedRevision", "acceptUnanswered");
        var revision = body.path("expectedRevision");
        var accept = body.path("acceptUnanswered");
        if (!revision.isIntegralNumber() || !revision.canConvertToLong() || revision.longValue() < 1
                || revision.longValue() > 4294967295L || !accept.isBoolean()) throw VALIDATION_ERROR.failure();
        if (p.status() != Status.IN_PROGRESS || p.itemCount() == 0) throw STATE_CONFLICT.failure();
        if (p.revision() != revision.longValue()) throw ANSWER_VERSION_CONFLICT.failure();
        if (p.answeredCount() < p.itemCount() && !accept.booleanValue()) throw UNANSWERED_CONFIRMATION_REQUIRED.failure();

        creation.create(owner, "submitPractice", key, practice + "/" + p.revision() + "/" + accept.booleanValue(), () -> {
            long submission = support.insert("INSERT INTO submission(user_id,practice_id,request_key) VALUES(?,?,?)",
                    owner, practice, key);
            var rows = new ArrayList<Object[]>();
            for (var snapshot : practices.snapshots(owner, p)) {
                var mark = mark(snapshot.question(), snapshot.item().answer());
                rows.add(new Object[]{owner, practice, id(snapshot.item().id()), mark.status().name(), mark.score()});
            }
            jdbc.batchUpdate("INSERT INTO grade(user_id,practice_id,practice_item_id,status,score) VALUES(?,?,?,?,?)", rows);
            wrong.add(owner, practice, null);
            jdbc.update("UPDATE practice SET status='SUBMITTED',revision=revision+1 WHERE user_id=? AND id=?",
                    owner, practice);
            return submission;
        });
        return receipt(owner, practice).orElseThrow(STATE_CONFLICT::failure);
    }

    static Mark mark(Question question, JsonNode answer) {
        var reference = question.referenceAnswer();
        if (question.needsSelfReview()) return new Mark(State.PENDING_SELF, null);
        if (answer == null) return new Mark(State.UNANSWERED, BigDecimal.ZERO);
        question.validateAnswer(answer);
        boolean correct = switch (question.autoRule()) {
            case "SET_EQUAL" -> keys(answer).equals(keys(reference));
            case "EXACT" -> answer.equals(reference);
            default -> throw INVALID_CONTENT.failure();
        };
        return new Mark(State.AUTO, correct ? question.maxScore() : BigDecimal.ZERO);
    }

    private static Set<String> keys(JsonNode value) {
        var keys = new HashSet<String>();
        for (var key : value.get("optionKeys")) if (!keys.add(key.asString())) throw INVALID_CONTENT.failure();
        return keys;
    }

    static Grade grade(ResultSet row, int index) throws SQLException {
        return new Grade(row.getString("id"), row.getString("practice_item_id"), State.valueOf(row.getString("status")),
                row.getBigDecimal("score"), row.getLong("revision"));
    }

    public Result result(long owner, long practice) {
        var p = practices.get(owner, practice);
        var submission = receipt(owner, practice).orElseThrow(NOT_SUBMITTED::failure);
        record Graded(Grade grade, String wrongItemId) {}
        var grades = jdbc.query("""
                SELECT g.*,o.wrong_item_id FROM grade g LEFT JOIN wrong_occurrence o
                  ON o.user_id=g.user_id AND o.practice_id=g.practice_id AND o.practice_item_id=g.practice_item_id
                WHERE g.user_id=? AND g.practice_id=?
                """, (r, i) -> new Graded(grade(r, i), r.getString("wrong_item_id")), owner, practice)
                .stream().collect(Collectors.toMap(row -> row.grade().practiceItemId(), row -> row));
        var items = new ArrayList<ResultItem>();
        BigDecimal score = BigDecimal.ZERO, max = BigDecimal.ZERO;
        int graded = 0, full = 0;
        for (var snapshot : practices.snapshots(owner, p)) {
            var item = snapshot.item();
            var q = snapshot.question();
            var row = grades.get(item.id());
            var grade = row.grade();
            items.add(new ResultItem(item, grade, q.referenceAnswer(), q.explanation(), row.wrongItemId()));
            if (grade.score() == null) continue;
            score = score.add(grade.score());
            max = max.add(q.maxScore());
            graded++;
            if (grade.score().compareTo(q.maxScore()) == 0) full++;
        }
        BigDecimal rate = graded == 0 ? null
                : BigDecimal.valueOf(full).divide(BigDecimal.valueOf(graded), 4, RoundingMode.HALF_UP);
        var todos = jdbc.query("""
                SELECT t.id,t.title,t.revision FROM todo t JOIN practice p
                  ON p.user_id=t.user_id AND p.course_id=t.course_id
                WHERE t.user_id=? AND p.id=? AND t.completed_at IS NULL AND t.removed_at IS NULL
                  AND t.updated_at<=? AND ((p.mode='WRONG_RETRY' AND t.wrong_item_id=p.source_wrong_id)
                    OR (p.mode<>'WRONG_RETRY' AND t.paper_id=p.paper_id))
                ORDER BY t.due_at IS NULL,t.due_at,t.id
                """, (r, i) -> new Match(r.getString(1), r.getString(2), r.getLong(3)),
                owner, practice, utc(submission.submittedAt()));
        return new Result(submission, p, score, max, graded, full, rate, graded - full, items.size() - graded,
                items.size() - p.answeredCount(), items, todos.stream().map(Match::id).toList(), todos);
    }

    public Grade selfGrade(long owner, long gradeId, String match, JsonNode body) {
        support.lock(owner);
        record Previous(Grade grade, long practice, BigDecimal max) {}
        var old = jdbc.query("""
                SELECT g.*,q.max_score FROM grade g
                JOIN practice_item i ON i.user_id=g.user_id AND i.practice_id=g.practice_id AND i.id=g.practice_item_id
                JOIN question_version q ON q.user_id=i.user_id AND q.id=i.question_version_id
                WHERE g.user_id=? AND g.id=?
                """, (r, i) -> new Previous(grade(r, i), r.getLong("practice_id"), r.getBigDecimal("max_score")),
                owner, gradeId).stream().findFirst().orElseThrow(NOT_FOUND::failure);
        var grade = old.grade();
        Revision.requireMatch(match, grade.revision());
        if (grade.status() != State.SELF && grade.status() != State.PENDING_SELF) throw NOT_SELF_GRADABLE.failure();
        fields(body, "score");
        var value = body.path("score");
        if (!value.isNumber()) throw VALIDATION_ERROR.failure();
        var score = value.decimalValue();
        if (score.signum() < 0 || score.compareTo(old.max()) > 0 || score.stripTrailingZeros().scale() > 2)
            throw INVALID_CONTENT.failure();
        if (grade.score() != null && grade.score().compareTo(score) == 0) return grade;
        if (jdbc.update("""
                UPDATE grade SET status='SELF',score=?,revision=revision+1 WHERE user_id=? AND id=? AND revision=?
                """, score, owner, gradeId, grade.revision()) != 1) throw VERSION_CONFLICT.failure();
        boolean wasWrong = grade.score() != null && grade.score().compareTo(old.max()) < 0;
        boolean isWrong = score.compareTo(old.max()) < 0;
        long item = id(grade.practiceItemId());
        if (!wasWrong && isWrong) wrong.add(owner, old.practice(), item);
        if (wasWrong && !isWrong) wrong.remove(owner, item);
        return new Grade(grade.id(), grade.practiceItemId(), State.SELF, score, grade.revision() + 1);
    }
}
