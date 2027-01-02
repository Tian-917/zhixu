package com.zhixu.privacy;

import java.util.List;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/** Live deletion and isolated restore use the same FK order, under the owner lock. */
@Component
class Erasure {
    private final JdbcTemplate db;

    Erasure(JdbcTemplate db) {
        this.db = db;
    }

    // All table names here are internal constants. Zero is reserved for all papers.
    int count(long owner, long paper, String table) {
        return db.queryForObject("SELECT COUNT(*) FROM " + table + " WHERE user_id=? AND paper_id=?",
                Integer.class, owner, paper);
    }

    static final String TARGET = """
            user_id=? AND (paper_id=? OR wrong_item_id IN
                (SELECT id FROM wrong_item WHERE user_id=? AND paper_id=?))
            """;

    int targets(long owner, long paper, String table) {
        return db.queryForObject("SELECT COUNT(*) FROM " + table + " WHERE " + TARGET,
                Integer.class, owner, paper, owner, paper);
    }

    void apply(long owner, String scope, long paper, long request) {
        boolean full = scope.equals("ALL_DATA") || scope.equals("ACCOUNT");
        if (full) {
            clear(owner, "todo", "todo_series", "exam");
        } else {
            db.update("""
                    UPDATE exam SET review_paper_id=NULL,revision=revision+1
                    WHERE user_id=? AND review_paper_id IS NOT NULL AND (?=0 OR review_paper_id=?)
                    """, owner, paper, paper);
            for (String table : List.of("todo", "todo_series")) {
                String unlink = "UPDATE " + table + " SET paper_id=NULL,wrong_item_id=NULL,revision=revision+1 WHERE ";
                if (paper == 0) {
                    db.update(unlink + "user_id=? AND (paper_id IS NOT NULL OR wrong_item_id IS NOT NULL)", owner);
                } else {
                    db.update(unlink + TARGET, owner, paper, owner, paper);
                }
            }
        }

        // Lock even UPLOADING rows before queuing keys. A concurrent copy can no longer recreate the object.
        String files = """
                SELECT f.id,f.object_key FROM stored_file f WHERE f.user_id=? AND (?=0 OR f.id IN
                    (SELECT j.file_id FROM parse_job j JOIN import_draft d
                     ON j.user_id=d.user_id AND j.id=d.parse_job_id WHERE d.user_id=? AND d.paper_id=?))
                FOR UPDATE
                """;
        var originals = db.query(files, (r, i) -> new Original(r.getLong(1), r.getString(2)),
                owner, paper, owner, paper);
        for (var file : originals) {
            db.update("INSERT INTO deletion_object(request_id,object_key) VALUES(?,?)", request, file.key);
        }
        if (paper == 0) {
            clear(owner, "import_draft", "parse_job", "stored_file");
            if (full) clear(owner, "idempotency_record", "local_import_mapping", "local_import_batch");
            else db.update("""
                    DELETE FROM idempotency_record WHERE user_id=? AND operation IN
                    ('startPractice','submitPractice','previewTextImport','createPaper','copyPaper',
                     'publishPaper','uploadFile','cancelUpload','retryParseJob')
                    """, owner);
        } else {
            db.update("""
                    UPDATE import_draft SET status='REMOVED',title='removed',paper_id=NULL,parse_job_id=NULL,
                        source_excerpt=NULL,candidates=NULL,revision=revision+1 WHERE user_id=? AND paper_id=?
                    """, owner, paper);
            for (var file : originals) {
                db.update("DELETE FROM parse_job WHERE user_id=? AND file_id=?", owner, file.id);
                db.update("DELETE FROM stored_file WHERE user_id=? AND id=?", owner, file.id);
            }
        }

        db.update("UPDATE paper SET current_version_id=NULL WHERE user_id=? AND (?=0 OR id=?)", owner, paper, paper);
        for (String table : List.of("wrong_occurrence", "grade", "submission", "answer")) {
            db.update("DELETE FROM " + table + """
                     WHERE user_id=? AND practice_id IN (SELECT id FROM practice WHERE user_id=? AND (?=0 OR paper_id=?))
                    """, owner, owner, paper, paper);
        }
        db.update("""
                DELETE FROM question_option WHERE user_id=? AND question_version_id IN
                  (SELECT id FROM question_version WHERE user_id=? AND (?=0 OR paper_id=?))
                """, owner, owner, paper, paper);
        for (String table : List.of("wrong_item", "practice_item", "practice", "question_version", "paper_version")) {
            db.update("DELETE FROM " + table + " WHERE user_id=? AND (?=0 OR paper_id=?)", owner, paper, paper);
        }
        db.update("DELETE FROM paper WHERE user_id=? AND (?=0 OR id=?)", owner, paper, paper);
        if (full) clear(owner, "schedule", "course", "lesson_slot", "semester");
        if (scope.equals("ACCOUNT")) {
            clear(owner, "auth_session");
            db.update("UPDATE app_user SET status='CLOSED',appid=NULL,openid=NULL WHERE id=?", owner);
        }
    }

    private record Original(long id, String key) {}

    private void clear(long owner, String... tables) {
        for (String table : tables) db.update("DELETE FROM " + table + " WHERE user_id=?", owner);
    }
}
