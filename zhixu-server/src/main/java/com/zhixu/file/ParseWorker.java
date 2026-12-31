package com.zhixu.file;

import java.io.IOException;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;

import com.zhixu.common.SafeLog;
import com.zhixu.course.AcademicSupport;
import jakarta.annotation.PreDestroy;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.json.JsonMapper;

@Component
public class ParseWorker {
    static final int MAX_ATTEMPTS = 3;
    record Claim(long id, long owner, long course, long file, UUID key, String type, String token, int attempt) {}
    private final JdbcTemplate jdbc;
    private final TransactionTemplate tx;
    private final AcademicSupport support;
    private final Optional<PrivateStorage> storage;
    private final JsonMapper json;
    private final Duration timeout;
    private final ExecutorService worker = Executors.newSingleThreadExecutor(r -> new Thread(r, "parse-worker"));
    private final AtomicBoolean busy = new AtomicBoolean();

    ParseWorker(JdbcTemplate jdbc, TransactionTemplate tx, AcademicSupport support, Optional<PrivateStorage> storage,
                JsonMapper json, @Value("${zhixu.parser.timeout:PT60S}") Duration timeout) {
        this.jdbc = jdbc;
        this.tx = tx;
        this.support = support;
        this.storage = storage;
        this.json = json;
        if (timeout.isNegative() || timeout.isZero() || timeout.compareTo(Duration.ofSeconds(60)) > 0)
            throw new IllegalArgumentException("zhixu.parser.timeout");
        this.timeout = timeout;
    }

    @Scheduled(fixedDelayString = "${zhixu.parser.poll:PT1S}", initialDelayString = "${zhixu.parser.poll:PT1S}")
    void schedule() {
        if (storage.isEmpty() || worker.isShutdown() || !busy.compareAndSet(false, true)) return;
        worker.execute(() -> {
            try {
                runOnce();
            } catch (RuntimeException failure) {
                SafeLog.unexpected(failure);
            } finally {
                busy.set(false);
            }
        });
    }

    @PreDestroy
    void stop() {
        worker.shutdownNow();
    }

    Claim claim() {
        return tx.execute(status -> {
            // A fixed lease outlives even the maximum process timeout. Fencing also covers long JVM pauses.
            jdbc.update("""
                    UPDATE parse_job SET status='FAILED',failure_code='PARSER_ERROR',lease_token=NULL,lease_until=NULL
                    WHERE status='RUNNING' AND lease_until<=UTC_TIMESTAMP(6) AND attempt>=? LIMIT 10
                    """, MAX_ATTEMPTS);
            String token = UUID.randomUUID().toString();
            var next = jdbc.query("""
                    SELECT j.id,j.user_id,j.course_id,j.file_id,f.object_key,f.media_type,j.attempt
                    FROM parse_job j JOIN stored_file f ON f.id=j.file_id AND f.user_id=j.user_id
                    WHERE f.status='READY' AND f.expires_at>UTC_TIMESTAMP(6) AND j.attempt<?
                      AND ((j.status='QUEUED' AND j.available_at<=UTC_TIMESTAMP(6))
                        OR (j.status='RUNNING' AND j.lease_until<=UTC_TIMESTAMP(6)))
                    ORDER BY j.available_at,j.id LIMIT 1 FOR UPDATE SKIP LOCKED
                    """, (r, i) -> new Claim(r.getLong(1), r.getLong(2), r.getLong(3), r.getLong(4),
                    UUID.fromString(r.getString(5)), r.getString(6), token, r.getInt(7) + 1), MAX_ATTEMPTS);
            if (next.isEmpty()) return null;
            var job = next.get(0);
            jdbc.update("""
                    UPDATE parse_job SET status='RUNNING',attempt=attempt+1,lease_token=UUID_TO_BIN(?),
                        lease_until=UTC_TIMESTAMP(6)+INTERVAL 75 SECOND,progress_percent=10,failure_code=NULL
                    WHERE id=?
                    """, token, job.id);
            return job;
        });
    }

    private boolean active(Claim job) {
        return jdbc.queryForObject("""
                SELECT COUNT(*) FROM parse_job j JOIN stored_file f ON f.id=j.file_id
                WHERE j.id=? AND j.status='RUNNING' AND j.lease_token=UUID_TO_BIN(?)
                  AND j.lease_until>UTC_TIMESTAMP(6) AND f.status='READY' AND f.expires_at>UTC_TIMESTAMP(6)
                """, Boolean.class, job.id, job.token);
    }

    public void runOnce() {
        var job = claim();
        if (job == null) return;
        DocumentParser.Result result;
        try {
            result = storage.orElseThrow().parse(job.key, job.type, () -> active(job), timeout);
        } catch (InterruptedException shutdown) {
            Thread.currentThread().interrupt();
            return;
        } catch (IOException | RuntimeException failure) {
            SafeLog.unexpected(failure);
            result = DocumentParser.Result.failed("PARSER_ERROR");
        }
        finish(job, result);
    }

    void finish(Claim job, DocumentParser.Result result) {
        String rows = result.failure() == null ? json.writeValueAsString(result.candidates()) : null;
        tx.executeWithoutResult(status -> {
            support.lock(job.owner);
            var ready = jdbc.queryForList("""
                    SELECT id FROM stored_file WHERE user_id=? AND id=? AND status='READY'
                      AND expires_at>UTC_TIMESTAMP(6) FOR UPDATE
                    """, Long.class, job.owner, job.file);
            if (ready.isEmpty()) return;
            boolean retry = "PARSER_ERROR".equals(result.failure()) && job.attempt == 1;
            String target = rows != null ? "REVIEW" : retry ? "QUEUED" : "FAILED";
            if (jdbc.update("""
                    UPDATE parse_job SET status=?,failure_code=?,progress_percent=?,lease_token=NULL,lease_until=NULL,
                        available_at=UTC_TIMESTAMP(6)+INTERVAL 5 SECOND
                    WHERE id=? AND user_id=? AND status='RUNNING' AND lease_token=UUID_TO_BIN(?)
                      AND lease_until>UTC_TIMESTAMP(6)
                    """, target, retry ? null : result.failure(), rows == null ? 0 : 100,
                    job.id, job.owner, job.token) != 1 || rows == null) return;
            // Preserve any existing review and its edits. uq_draft_job also guards against duplicate writes.
            jdbc.update("""
                    INSERT INTO import_draft(user_id,course_id,parse_job_id,source_type,title,source_excerpt,candidates,expires_at)
                    SELECT user_id,?,?,'FILE',LEFT(original_name,160),?,?,expires_at FROM stored_file
                    WHERE user_id=? AND id=?
                    ON DUPLICATE KEY UPDATE id=import_draft.id
                    """, job.course, job.id, result.text(), rows, job.owner, job.file);
        });
    }
}
