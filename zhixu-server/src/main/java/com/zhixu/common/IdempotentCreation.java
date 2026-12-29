package com.zhixu.common;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.function.LongSupplier;

import com.zhixu.common.web.ApiError;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class IdempotentCreation {
    private final JdbcTemplate jdbc;

    public IdempotentCreation(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /** Call with an authenticated owner, server operation name and normalized input
     * including path parameters. Re-read the returned ID under that owner before responding. */
    @Transactional
    public long create(long owner, String operation, String key, String normalizedInput, LongSupplier insert) {
        return execute(owner, operation, key, normalizedInput, insert).id();
    }

    public record Result(long id, boolean replay) {}

    @Transactional
    public Result execute(long owner, String operation, String key, String normalizedInput, LongSupplier insert) {
        if (key == null || !key.matches("[A-Za-z0-9_-]{16,80}")) {
            throw ApiError.VALIDATION_ERROR.failure();
        }
        byte[] digest = digest(normalizedInput);
        // Lock before checking the key so simultaneous first attempts cannot both insert.
        var users = jdbc.queryForList("SELECT id FROM app_user WHERE id=? AND status='ACTIVE' FOR UPDATE",
                Long.class, owner);
        if (users.isEmpty()) {
            throw ApiError.UNAUTHENTICATED.failure();
        }
        jdbc.update("""
                DELETE FROM idempotency_record WHERE user_id=? AND operation=? AND request_key=?
                    AND expires_at <= UTC_TIMESTAMP(6)
                """, owner, operation, key);
        var existing = jdbc.query("""
                SELECT input_digest, resource_id FROM idempotency_record
                WHERE user_id=? AND operation=? AND request_key=? FOR UPDATE
                """, (row, index) -> {
            if (!MessageDigest.isEqual(digest, row.getBytes(1))) {
                throw ApiError.IDEMPOTENCY_CONFLICT.failure();
            }
            return row.getLong(2);
        }, owner, operation, key);
        if (!existing.isEmpty()) {
            return new Result(existing.get(0), true);
        }
        long id = insert.getAsLong();
        jdbc.update("""
                INSERT INTO idempotency_record (user_id, operation, request_key, input_digest, resource_id, expires_at)
                VALUES (?, ?, ?, ?, ?, UTC_TIMESTAMP(6) + INTERVAL 1 DAY)
                """, owner, operation, key, digest, id);
        return new Result(id, false);
    }

    private static byte[] digest(String input) {
        try {
            return MessageDigest.getInstance("SHA-256").digest(input.getBytes(StandardCharsets.UTF_8));
        } catch (NoSuchAlgorithmException unavailable) {
            throw new IllegalStateException(unavailable);
        }
    }
}
