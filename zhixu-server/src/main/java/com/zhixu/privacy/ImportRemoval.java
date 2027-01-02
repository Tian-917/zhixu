package com.zhixu.privacy;

import java.util.UUID;

import org.springframework.jdbc.core.JdbcTemplate;

/** Keep the removal even if a later paper deletion unlinks the original job and draft. */
public final class ImportRemoval {
    private ImportRemoval() {}

    public static void record(JdbcTemplate db, long owner, String scope, long id) {
        db.update("""
                INSERT INTO deletion_request(user_id,scope,resource_id,status,receipt_token_digest,
                    request_key,expires_at,finished_at)
                VALUES(?,?,?,'DONE',RANDOM_BYTES(32),?,UTC_TIMESTAMP(6)+INTERVAL 30 DAY,UTC_TIMESTAMP(6))
                """, owner, scope, id, UUID.randomUUID().toString());
    }
}
