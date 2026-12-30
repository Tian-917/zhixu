package com.zhixu.file;

import java.io.*;
import java.security.*;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.Semaphore;

import com.zhixu.common.IdempotentCreation;
import com.zhixu.common.web.ApiError;
import com.zhixu.course.AcademicSupport;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.multipart.MultipartFile;

import static com.zhixu.common.UtcTime.instant;
import static com.zhixu.common.web.ApiError.*;

@Service
class FileService {
    static final long MAX_SIZE = 5L << 20;
    static final String DOCX = "application/vnd.openxmlformats-officedocument.wordprocessingml.document";
    record Metadata(String id, String originalName, String mediaType, long sizeBytes, String status, Instant expiresAt) {}
    record Job(String id, String fileId, String courseId, String status, int progressPercent, int attempt,
               String draftId, String failure, Instant updatedAt) {}
    record Accepted(Metadata file, Job job) {}
    record Result(Accepted value, boolean replay) {}
    record Original(Metadata file, UUID key) {}

    private final JdbcTemplate jdbc;
    private final TransactionTemplate tx;
    private final AcademicSupport support;
    private final IdempotentCreation creation;
    private final FileCleanup cleanup;
    private final Optional<PrivateStorage> storage;
    private final Semaphore checks = new Semaphore(1);

    FileService(JdbcTemplate jdbc, TransactionTemplate tx, AcademicSupport support,
                IdempotentCreation creation, FileCleanup cleanup, Optional<PrivateStorage> storage) {
        this.jdbc = jdbc;
        this.tx = tx;
        this.support = support;
        this.creation = creation;
        this.cleanup = cleanup;
        this.storage = storage;
    }

    private static String type(String name, MultipartFile file) {
        if (file.getSize() > MAX_SIZE) throw FILE_TOO_LARGE.failure();
        if (file.isEmpty()) throw INVALID_FILE.failure();
        if (name == null || name.length() > 255 || !name.matches("(?i)[^/\\\\\\p{Cntrl}]+\\.(pdf|docx)")) {
            throw FILE_TYPE.failure();
        }
        boolean pdf = name.toLowerCase(Locale.ROOT).endsWith(".pdf");
        String mime = file.getContentType();
        if (mime != null && !mime.equalsIgnoreCase("application/octet-stream")
                && !mime.equalsIgnoreCase(pdf ? "application/pdf" : DOCX)) throw FILE_TYPE.failure();
        return pdf ? "PDF" : "DOCX";
    }

    private static String digest(MultipartFile file) throws IOException {
        try (var input = new DigestInputStream(file.getInputStream(), MessageDigest.getInstance("SHA-256"))) {
            input.transferTo(OutputStream.nullOutputStream());
            return HexFormat.of().formatHex(input.getMessageDigest().digest());
        } catch (NoSuchAlgorithmException unavailable) {
            throw new IllegalStateException();
        }
    }

    Result upload(long owner, long course, String request, String name, MultipartFile file) throws IOException {
        var store = storage.orElseThrow(STORAGE_UNAVAILABLE::failure);
        if (name == null) name = file.getOriginalFilename();
        String type = type(name, file);
        String fingerprint = course + "/" + digest(file) + "/" + name;
        UUID key = UUID.randomUUID();
        String original = name;
        var record = creation.execute(owner, "uploadFile", request, fingerprint, () -> {
            support.requireActive(owner, course, null);
            if (!jdbc.queryForList("""
                    SELECT resource_id FROM idempotency_record WHERE user_id=? AND operation='cancelUpload'
                        AND request_key=? AND expires_at>UTC_TIMESTAMP(6)
                    """, Long.class, owner, request).isEmpty()) throw RESOURCE_GONE.failure();
            if (jdbc.queryForObject("""
                    SELECT COUNT(CASE WHEN purge_reason IS NULL OR purge_reason<>'RATE_LIMITED' THEN 1 END)>=20
                           OR COUNT(CASE WHEN status<>'PURGED' THEN 1 END)>0
                    FROM stored_file WHERE user_id=? AND (created_at>UTC_TIMESTAMP(6)-INTERVAL 1 DAY OR status<>'PURGED')
                    """, Boolean.class, owner)) throw UPLOAD_QUOTA.failure();
            return support.insert("""
                    INSERT INTO stored_file(user_id,object_key,original_name,media_type,size_bytes,expires_at)
                    VALUES(?,?,?,?,?,UTC_TIMESTAMP(6)+INTERVAL 5 MINUTE)
                    """, owner, key.toString(), original, type, file.getSize());
        });
        long id = record.id();
        if (record.replay()) return new Result(accepted(owner, id), true);

        boolean acquired = checks.tryAcquire();
        try {
            if (!acquired) throw RATE_LIMITED.failure();
            // Serialize only the bounded copy with deletion. Never hold a DB lock during validation.
            tx.executeWithoutResult(status -> {
                if (jdbc.queryForList("""
                        SELECT id FROM stored_file WHERE user_id=? AND id=? AND status='UPLOADING' FOR UPDATE
                        """, Long.class, owner, id).isEmpty()) throw RESOURCE_GONE.failure();
                try (var input = file.getInputStream()) {
                    store.write(key, input, file.getSize());
                } catch (IOException failure) {
                    throw STORAGE_UNAVAILABLE.failure();
                }
            });
            store.validate(key, type);
            return tx.execute(status -> {
                support.lock(owner);
                support.requireActive(owner, course, null);
                int updated = jdbc.update("""
                        UPDATE stored_file SET status='READY',expires_at=UTC_TIMESTAMP(6)+INTERVAL 1 DAY
                        WHERE user_id=? AND id=? AND status='UPLOADING' AND expires_at>UTC_TIMESTAMP(6)
                        """, owner, id);
                if (updated != 1) throw RESOURCE_GONE.failure();
                jdbc.update("INSERT INTO parse_job(user_id,file_id,course_id) VALUES(?,?,?)", owner, id, course);
                return new Result(accepted(owner, id), false);
            });
        } catch (IOException | RuntimeException failure) {
            var reason = failure instanceof ApiError.Failure known ? known.error() : STORAGE_UNAVAILABLE;
            cleanup.remove(owner, id, reason.name());
            throw reason.failure();
        } finally {
            if (acquired) checks.release();
        }
    }

    Original lookup(long owner, long id) {
        return jdbc.query("""
                SELECT *,expires_at<=UTC_TIMESTAMP(6) AS expired FROM stored_file WHERE user_id=? AND id=?
                """, (r, i) -> {
            if (r.getBoolean("expired")) throw RESOURCE_GONE.failure();
            String state = r.getString("status");
            if (state.equals("UPLOADING")) throw UPLOAD_BUSY.failure();
            if (!state.equals("READY")) throw RESOURCE_GONE.failure();
            return new Original(new Metadata(r.getString("id"), r.getString("original_name"),
                    r.getString("media_type"), r.getLong("size_bytes"), state, instant(r, "expires_at")),
                    UUID.fromString(r.getString("object_key")));
        }, owner, id).stream().findFirst().orElseThrow(NOT_FOUND::failure);
    }

    InputStream open(Original original) {
        try {
            return storage.orElseThrow(STORAGE_UNAVAILABLE::failure).open(original.key());
        } catch (IOException unavailable) {
            throw STORAGE_UNAVAILABLE.failure();
        }
    }

    Optional<Accepted> current(long owner) {
        return jdbc.queryForList("""
                SELECT id FROM stored_file WHERE user_id=? AND status='READY' AND expires_at>UTC_TIMESTAMP(6)
                ORDER BY id DESC LIMIT 1
                """, Long.class, owner).stream().findFirst().map(id -> accepted(owner, id));
    }

    private Accepted accepted(long owner, long id) {
        var file = lookup(owner, id).file();
        return jdbc.query("""
                SELECT * FROM parse_job WHERE user_id=? AND file_id=?
                """, (r, i) -> new Accepted(file, new Job(r.getString("id"), file.id(), r.getString("course_id"),
                r.getString("status"), r.getInt("progress_percent"), r.getInt("attempt"), null, null,
                instant(r, "updated_at"))), owner, id).stream().findFirst().orElseThrow(RESOURCE_GONE::failure);
    }
}
