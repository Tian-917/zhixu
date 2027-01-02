package com.zhixu.privacy;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HexFormat;
import java.util.Set;
import java.util.UUID;

import com.zhixu.file.FileCleanup;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

/** Offline only. Feed the verified, independent ledger before opening a restored database to clients. */
@Component
public class DeletionReplay {
    private final JdbcTemplate db;
    private final TransactionTemplate tx;
    private final Erasure erasure;

    DeletionReplay(JdbcTemplate db, TransactionTemplate tx, Erasure erasure) {
        this.db = db;
        this.tx = tx;
        this.erasure = erasure;
    }

    public void replay(Path ledger, long expectedRows) throws IOException {
        try (var lines = Files.lines(ledger)) {
            if (lines.count() != expectedRows) throw new IllegalStateException("Incomplete ledger");
        }
        long count = 0;
        try (var reader = Files.newBufferedReader(ledger)) {
            for (String line; (line = reader.readLine()) != null;) {
                String[] row = line.split("\t", -1);
                tx.executeWithoutResult(status -> restore(row));
                count++;
            }
        }
        if (count != expectedRows) throw new IllegalStateException("Incomplete ledger");
        db.update("DELETE FROM auth_session");
    }

    private void restore(String[] row) {
        if (row.length != 7) throw new IllegalArgumentException("Invalid ledger");
        long owner = Long.parseLong(row[0]);
        String scope = row[1];
        long resource = Long.parseLong(row[2]);
        String key = UUID.fromString(row[3]).toString();
        byte[] digest = HexFormat.of().parseHex(row[4]);
        if (!Set.of("ACCOUNT","ALL_DATA","LEARNING","PAPER","FILE","DRAFT").contains(scope)
                || Set.of("PAPER","FILE","DRAFT").contains(scope) != (resource > 0)
                || resource < 0 || owner <= 0 || digest.length != 32) {
            throw new IllegalArgumentException("Invalid ledger entry");
        }
        if (db.queryForList("SELECT id FROM app_user WHERE id=? FOR UPDATE", Long.class, owner).isEmpty()) return;
        // The marker and the original wipe always commit together. Never wipe work created after a prior wipe.
        if (!db.queryForList("SELECT id FROM deletion_request WHERE request_key=?", Long.class, key).isEmpty()) return;
        db.update("""
                INSERT INTO deletion_request(user_id,scope,resource_id,request_key,receipt_token_digest,created_at,expires_at)
                VALUES(?,?,NULLIF(?,0),?,?,?,?)
                """, owner, scope, resource, key, digest, row[5], row[6]);
        switch (scope) {
            case "FILE" -> FileCleanup.revoke(db, owner, resource, "RESTORED");
            case "DRAFT" -> db.update("""
                    UPDATE import_draft SET status='REMOVED',title='removed',source_excerpt=NULL,candidates=NULL,
                        expires_at=NULL,revision=revision+1 WHERE user_id=? AND id=? AND status='REVIEW'
                    """, owner, resource);
            default -> erasure.apply(owner, scope, resource, db.queryForObject("SELECT LAST_INSERT_ID()", Long.class));
        }
    }
}
