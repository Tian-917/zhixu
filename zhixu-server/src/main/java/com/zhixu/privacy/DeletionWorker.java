package com.zhixu.privacy;

import java.io.IOException;
import java.util.Optional;
import java.util.UUID;

import com.zhixu.common.SafeLog;
import com.zhixu.file.PrivateStorage;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
public class DeletionWorker {
    private final JdbcTemplate db;
    private final Optional<PrivateStorage> storage;

    DeletionWorker(JdbcTemplate db, Optional<PrivateStorage> storage) {
        this.db = db;
        this.storage = storage;
    }

    @Scheduled(initialDelayString = "PT5S", fixedDelayString = "PT10S")
    public void sweep() {
        for (long id : db.queryForList("""
                SELECT id FROM deletion_request WHERE status<>'DONE'
                AND (retry_at IS NULL OR retry_at<=UTC_TIMESTAMP(6)) ORDER BY id LIMIT 50
                """, Long.class)) {
            if (db.update("""
                    UPDATE deletion_request SET status='RUNNING',retry_at=UTC_TIMESTAMP(6)+INTERVAL 2 MINUTE
                    WHERE id=? AND status<>'DONE' AND (retry_at IS NULL OR retry_at<=UTC_TIMESTAMP(6))
                    """, id) == 0) continue;
            try {
                for (var key : db.queryForList("SELECT object_key FROM deletion_object WHERE request_id=?",
                        String.class, id)) {
                    storage.orElseThrow(IOException::new).delete(UUID.fromString(key));
                    db.update("DELETE FROM deletion_object WHERE request_id=? AND object_key=?", id, key);
                }
                // A later account wipe must not report completion while an older object is still pending.
                if (db.queryForObject("""
                        SELECT EXISTS(SELECT 1 FROM deletion_request current_request
                            JOIN deletion_request prior ON prior.user_id=current_request.user_id AND prior.id<current_request.id
                            JOIN deletion_object o ON o.request_id=prior.id
                            WHERE current_request.id=? AND current_request.scope IN ('LEARNING','ALL_DATA','ACCOUNT'))
                        """, Boolean.class, id)) {
                    db.update("""
                            UPDATE deletion_request SET status='PENDING',retry_at=UTC_TIMESTAMP(6)+INTERVAL 1 MINUTE
                            WHERE id=? AND status='RUNNING'
                            """, id);
                    continue;
                }
                db.update("""
                        UPDATE deletion_request SET status='DONE',finished_at=UTC_TIMESTAMP(6),retry_at=NULL
                        WHERE id=? AND NOT EXISTS (SELECT 1 FROM deletion_object WHERE request_id=?)
                        """, id, id);
            } catch (IOException | RuntimeException failure) {
                SafeLog.unexpected(failure);
                db.update("""
                        UPDATE deletion_request SET status='FAILED',retry_at=UTC_TIMESTAMP(6)+INTERVAL 1 MINUTE
                        WHERE id=? AND status='RUNNING'
                        """, id);
            }
        }
        db.update("DELETE FROM auth_session WHERE expires_at<=UTC_TIMESTAMP(6) LIMIT 100");
        db.update("DELETE FROM idempotency_record WHERE expires_at<=UTC_TIMESTAMP(6) LIMIT 100");
        db.update("DELETE FROM deletion_request WHERE status='DONE' AND expires_at<=UTC_TIMESTAMP(6) LIMIT 100");
        db.update("""
                DELETE FROM app_user WHERE status='CLOSED' AND NOT EXISTS
                (SELECT 1 FROM deletion_request d WHERE d.user_id=app_user.id) LIMIT 100
                """);
    }
}
