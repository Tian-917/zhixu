package com.zhixu.question;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;

import com.zhixu.course.AcademicSupport;
import com.zhixu.question.Question.Option;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

@Repository
public class QuestionStore {
    private final JdbcTemplate jdbc;
    private final AcademicSupport support;
    private final JsonMapper json;

    QuestionStore(JdbcTemplate jdbc, AcademicSupport support, JsonMapper json) {
        this.jdbc = jdbc;
        this.support = support;
        this.json = json;
    }

    private JsonNode read(String value) {
        return value == null ? null : json.readTree(value);
    }

    public List<Question> load(long owner, long paper, long version) {
        return readQuestions("q.user_id=? AND q.paper_id=? AND q.paper_version_id=?", owner, paper, version);
    }

    public Question forAnswer(long owner, long question) {
        return readQuestions("q.user_id=? AND q.id=?", owner, question).get(0);
    }

    private List<Question> readQuestions(String where, Object... params) {
        var choices = new HashMap<String, List<Option>>();
        jdbc.query("""
                SELECT o.* FROM question_option o JOIN question_version q
                  ON o.user_id=q.user_id AND o.question_version_id=q.id
                WHERE
                """ + where + " ORDER BY o.position", r -> {
            choices.computeIfAbsent(r.getString("question_version_id"), key -> new ArrayList<>())
                    .add(new Option(r.getString("option_key"), r.getString("body")));
        }, params);
        return jdbc.query("""
                SELECT * FROM question_version q WHERE
                """ + where + " ORDER BY position", (r, i) -> new Question(r.getString("id"), r.getInt("position"), r.getString("question_type"),
                r.getString("stem"), r.getBigDecimal("max_score"), choices.getOrDefault(r.getString("id"), List.of()),
                read(r.getString("reference_answer")), r.getString("auto_rule"), r.getString("explanation"),
                read(r.getString("source_location"))), params);
    }

    // Called inside the paper write transaction after locking the owner and checking the draft marker.
    public void replaceDraft(long owner, long paper, long version, List<Question> items) {
        if (jdbc.queryForList("""
                SELECT id FROM paper_version WHERE user_id=? AND paper_id=? AND id=? AND published_at IS NULL FOR UPDATE
                """, Long.class, owner, paper, version).isEmpty()) throw new IllegalStateException("Draft required");
        jdbc.update("""
                DELETE o FROM question_option o JOIN question_version q
                  ON o.user_id=q.user_id AND o.question_version_id=q.id
                WHERE q.user_id=? AND q.paper_id=? AND q.paper_version_id=?
                """, owner, paper, version);
        jdbc.update("DELETE FROM question_version WHERE user_id=? AND paper_id=? AND paper_version_id=?",
                owner, paper, version);
        var choices = new ArrayList<Object[]>();
        for (var q : items) {
            long question = support.insert("""
                    INSERT INTO question_version(user_id,paper_id,paper_version_id,position,question_type,stem,
                        max_score,reference_answer,auto_rule,explanation,source_location) VALUES(?,?,?,?,?,?,?,?,?,?,?)
                    """, owner, paper, version, q.position(), q.type(), q.stem(), q.maxScore(),
                    q.referenceAnswer() == null ? null : json.writeValueAsString(q.referenceAnswer()),
                    q.autoRule(), q.explanation(), q.source() == null ? null : json.writeValueAsString(q.source()));
            int pos = 0;
            for (Option option : q.options()) choices.add(new Object[]{owner, question, option.key(), ++pos, option.body()});
        }
        if (!choices.isEmpty()) jdbc.batchUpdate("""
                INSERT INTO question_option(user_id,question_version_id,option_key,position,body) VALUES(?,?,?,?,?)
                """, choices);
    }
}
