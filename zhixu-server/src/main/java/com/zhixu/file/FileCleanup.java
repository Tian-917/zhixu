package com.zhixu.file;

import java.io.IOException;
import java.util.Optional;
import java.util.UUID;

import com.zhixu.common.IdempotentCreation;
import com.zhixu.common.SafeLog;
import com.zhixu.course.AcademicSupport;
import com.zhixu.privacy.ImportRemoval;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

import static com.zhixu.common.web.ApiError.*;

@Component
public class FileCleanup {
    private final JdbcTemplate jdbc;
    private final TransactionTemplate tx;
    private final Optional<PrivateStorage> storage;
    private final AcademicSupport support;
    private final IdempotentCreation creation;

    FileCleanup(JdbcTemplate jdbc, TransactionTemplate tx, Optional<PrivateStorage> storage,
                AcademicSupport support, IdempotentCreation creation) {
        this.jdbc = jdbc;
        this.tx = tx;
        this.storage = storage;
        this.support = support;
        this.creation = creation;
    }

    // Cover aborts before the multipart request reaches the controller as well as lost responses.
    void cancel(long owner, String key) {
        long id = tx.execute(status -> {
            var result = creation.execute(owner, "cancelUpload", key, "", () ->
                    jdbc.queryForList("""
                            SELECT resource_id FROM idempotency_record WHERE user_id=? AND operation='uploadFile'
                              AND request_key=? AND expires_at>UTC_TIMESTAMP(6)
                            """, Long.class, owner, key).stream().findFirst().orElse(0L));
            if (result.id() != 0) mark(owner, result.id(), "CANCELLED");
            return result.id();
        });
        if (id != 0) purge(id);
    }

    void remove(long owner, long id, String reason) {
        tx.executeWithoutResult(status -> {
            support.lock(owner);
            mark(owner, id, reason);
        });
        purge(id);
    }

    // Caller holds the owner lock. Keep revocation atomic with the draft/paper transaction.
    public void closeReview(long owner, long job, boolean confirmed) {
        long file = jdbc.queryForObject("SELECT file_id FROM parse_job WHERE user_id=? AND id=?",
                Long.class, owner, job);
        if (confirmed && jdbc.update("""
                UPDATE parse_job SET status='CONFIRMED' WHERE user_id=? AND id=? AND status='REVIEW'
                """, owner, job) != 1) throw RESOURCE_GONE.failure();
        mark(owner, file, confirmed ? "CONFIRMED" : "CANCELLED");
    }

    private void mark(long owner, long id, String reason) {
        String state = jdbc.queryForList("""
                SELECT status FROM stored_file WHERE user_id=? AND id=? FOR UPDATE
                """, String.class, owner, id).stream().findFirst().orElseThrow(NOT_FOUND::failure);
        if (state.equals("PURGED") || state.equals("PURGE_PENDING")) return;
        // A failed acknowledgement must not undo an already committed acceptance.
        if (!state.equals("UPLOADING") && !reason.equals("CANCELLED") && !reason.equals("DELETED")
                && !reason.equals("EXPIRED") && !reason.equals("CONFIRMED")) return;
        ImportRemoval.record(jdbc, owner, "FILE", id);
        revoke(jdbc, owner, id, reason);
    }

    // Also used during offline restore. The ledger entry already exists in that transaction.
    public static void revoke(JdbcTemplate jdbc, long owner, long id, String reason) {
        jdbc.update("""
                UPDATE stored_file SET status='PURGE_PENDING',original_name='removed',purge_reason=?,
                    retry_at=UTC_TIMESTAMP(6) WHERE user_id=? AND id=?
                """, reason, owner, id);
        jdbc.update("""
                UPDATE parse_job SET status='CANCELLED',failure_code=NULL,lease_token=NULL,lease_until=NULL
                WHERE user_id=? AND file_id=? AND status IN ('QUEUED','RUNNING','REVIEW','FAILED')
                """, owner, id);
        jdbc.update("""
                UPDATE import_draft d JOIN parse_job j ON j.user_id=d.user_id AND j.id=d.parse_job_id
                SET d.status='REMOVED',d.title='removed',d.source_excerpt=NULL,d.candidates=NULL,d.expires_at=NULL,
                    d.revision=d.revision+1
                WHERE j.user_id=? AND j.file_id=? AND d.status='REVIEW'
                """, owner, id);
    }

    // Only remove the object after the durable, unreadable PURGE_PENDING transition.
    private void purge(long id) {
        if (storage.isEmpty()) return;
        int claimed = jdbc.update("""
                UPDATE stored_file SET purge_attempts=purge_attempts+1,retry_at=UTC_TIMESTAMP(6)+INTERVAL 1 MINUTE
                WHERE id=? AND status='PURGE_PENDING' AND (retry_at IS NULL OR retry_at<=UTC_TIMESTAMP(6))
                """, id);
        if (claimed == 0) return;
        try {
            var key = jdbc.queryForObject("SELECT object_key FROM stored_file WHERE id=?", String.class, id);
            storage.get().delete(UUID.fromString(key));
            jdbc.update("""
                    UPDATE stored_file SET status='PURGED',purged_at=UTC_TIMESTAMP(6),retry_at=NULL
                    WHERE id=? AND status='PURGE_PENDING'
                    """, id);
        } catch (IOException | RuntimeException failure) {
            SafeLog.unexpected(failure);
        }
    }

    @Scheduled(initialDelayString = "PT1M", fixedDelayString = "PT1M")
    public void sweep() {
        if (storage.isEmpty()) return;
        record Due(long owner, long id, String state) {}
        var due = jdbc.query("""
                SELECT user_id,id,status FROM stored_file
                WHERE (status IN ('READY','UPLOADING') AND expires_at<=UTC_TIMESTAMP(6))
                   OR (status='PURGE_PENDING' AND (retry_at IS NULL OR retry_at<=UTC_TIMESTAMP(6)))
                ORDER BY COALESCE(retry_at,expires_at),id LIMIT 100
                """, (r, i) -> new Due(r.getLong(1), r.getLong(2), r.getString(3)));
        for (var row : due) {
            try {
                if (!row.state.equals("PURGE_PENDING")) {
                    tx.executeWithoutResult(status -> {
                        jdbc.queryForList("SELECT id FROM app_user WHERE id=? FOR UPDATE", Long.class, row.owner);
                        if (!jdbc.queryForList("""
                                SELECT id FROM stored_file WHERE id=? AND status=? AND expires_at<=UTC_TIMESTAMP(6)
                                FOR UPDATE
                                """, Long.class, row.id, row.state).isEmpty()) {
                            mark(row.owner, row.id, row.state.equals("READY") ? "EXPIRED" : "INTERRUPTED");
                        }
                    });
                }
                purge(row.id);
            } catch (RuntimeException failure) {
                SafeLog.unexpected(failure);
            }
        }
    }
}
