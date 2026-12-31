package com.zhixu.practice;

import java.time.LocalDateTime;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/** Only called on first grading or a change across the full-score boundary, under the owner lock. */
@Repository
class WrongOccurrences {
    private final JdbcTemplate jdbc;

    WrongOccurrences(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    // A practice contains each question version at most once. A null item selects the whole submission.
    private static final String WRONG = """
            FROM grade g JOIN practice_item i
              ON i.user_id=g.user_id AND i.practice_id=g.practice_id AND i.id=g.practice_item_id
            JOIN question_version q ON q.user_id=i.user_id AND q.id=i.question_version_id
            JOIN practice p ON p.user_id=g.user_id AND p.id=g.practice_id
            WHERE g.user_id=? AND g.practice_id=? AND (? IS NULL OR i.id=?) AND g.score < q.max_score
            """;

    void add(long owner, long practice, Long item) {
        jdbc.update("""
                INSERT INTO wrong_item(user_id,course_id,paper_id,paper_version_id,question_version_id,
                                       question_type,wrong_count,last_wrong_at)
                SELECT g.user_id,p.course_id,i.paper_id,i.paper_version_id,q.id,q.question_type,1,g.updated_at
                """ + WRONG + """
                ON DUPLICATE KEY UPDATE wrong_count=wrong_item.wrong_count+1, status='LEARNING',
                  last_wrong_at=GREATEST(wrong_item.last_wrong_at,g.updated_at),revision=wrong_item.revision+1
                """, owner, practice, item, item);
        jdbc.update("""
                INSERT INTO wrong_occurrence(user_id,practice_id,practice_item_id,question_version_id,wrong_item_id,occurred_at)
                SELECT g.user_id,g.practice_id,i.id,q.id,
                  (SELECT w.id FROM wrong_item w WHERE w.user_id=g.user_id AND w.question_version_id=q.id),g.updated_at
                """ + WRONG, owner, practice, item, item);
    }

    void remove(long owner, long item) {
        var ids = jdbc.queryForList("SELECT wrong_item_id FROM wrong_occurrence WHERE user_id=? AND practice_item_id=?",
                Long.class, owner, item);
        if (ids.isEmpty()) return;
        long wrong = ids.get(0);
        jdbc.update("DELETE FROM wrong_occurrence WHERE user_id=? AND practice_item_id=?", owner, item);
        record Remaining(int count, LocalDateTime last) {}
        var remaining = jdbc.queryForObject("""
                SELECT COUNT(*),MAX(occurred_at) FROM wrong_occurrence WHERE user_id=? AND wrong_item_id=?
                """, (r, i) -> new Remaining(r.getInt(1), r.getObject(2, LocalDateTime.class)), owner, wrong);
        if (remaining.count() > 0) {
            jdbc.update("""
                    UPDATE wrong_item SET wrong_count=?,last_wrong_at=?,revision=revision+1 WHERE user_id=? AND id=?
                    """, remaining.count(), remaining.last(), owner, wrong);
            return;
        }
        discard(owner, wrong);
    }

    void discard(long owner, long wrong) {
        jdbc.update("DELETE FROM wrong_occurrence WHERE user_id=? AND wrong_item_id=?", owner, wrong);
        for (String table : new String[]{"todo_series", "todo"}) {
            jdbc.update("UPDATE " + table + " SET wrong_item_id=NULL,revision=revision+1 WHERE user_id=? AND wrong_item_id=?",
                    owner, wrong);
        }
        jdbc.update("DELETE FROM wrong_item WHERE user_id=? AND id=?", owner, wrong);
    }
}
