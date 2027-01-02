package com.zhixu.privacy;

import java.nio.charset.StandardCharsets;
import java.security.*;
import java.time.Instant;
import java.util.*;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

import com.zhixu.common.web.Revision;
import com.zhixu.course.AcademicSupport;
import com.zhixu.paper.PaperService;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;

import static com.zhixu.common.UtcTime.instant;
import static com.zhixu.common.web.ApiError.*;

@Service
@Transactional
public class PrivacyService {
    record Summary(int semesterCount, int courseCount, int scheduleCount, int todoCount, int examCount,
                   int paperCount, int practiceCount, int wrongItemCount, int fileCount, int draftCount) {}
    record Receipt(String id, String scope, String status, Instant createdAt, Instant expiresAt, Instant finishedAt) {}
    record Preview(String paperId, String confirmationToken, Instant expiresAt, int versionCount, int questionCount,
                   int practiceCount, int wrongItemCount, int examLinkCount, int todoLinkCount) {}
    record Tagged(long revision, Preview preview) {}

    private final JdbcTemplate db;
    private final AcademicSupport support;
    private final PaperService papers;
    private final Erasure erasure;
    private final SecretKeySpec previewKey;

    PrivacyService(JdbcTemplate db, AcademicSupport support, PaperService papers, Erasure erasure) {
        this.db = db;
        this.support = support;
        this.papers = papers;
        this.erasure = erasure;
        byte[] key = new byte[32];
        new SecureRandom().nextBytes(key);
        previewKey = new SecretKeySpec(key, "HmacSHA256");
    }

    private int count(long owner, String source) {
        return db.queryForObject("SELECT COUNT(*) FROM " + source + " WHERE user_id=?", Integer.class, owner);
    }

    public Summary summary(long owner) {
        support.lock(owner);
        return new Summary(count(owner, "semester"), count(owner, "course"), count(owner, "schedule"),
                count(owner, "todo"), count(owner, "exam"), count(owner, "paper"), count(owner, "practice"),
                count(owner, "wrong_item"), count(owner, "stored_file"), count(owner, "import_draft"));
    }

    private static byte[] digest(String token) {
        try {
            return MessageDigest.getInstance("SHA-256").digest(token.getBytes(StandardCharsets.UTF_8));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private static boolean valid(String key, String token) {
        return key != null && key.matches("[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}")
                && token != null && token.matches("[A-Za-z0-9_-]{43}");
    }

    public Receipt receipt(String key, String token) {
        if (!valid(key, token)) throw NOT_FOUND.failure();
        return db.query("""
                SELECT scope,status,created_at,expires_at,finished_at FROM deletion_request
                WHERE request_key=? AND receipt_token_digest=? AND expires_at>UTC_TIMESTAMP(6) AND scope IN ('ACCOUNT','ALL_DATA','LEARNING')
                """, (r, i) -> new Receipt(key, r.getString(1), r.getString(2), instant(r, "created_at"),
                instant(r, "expires_at"), instant(r, "finished_at")), key, digest(token))
                .stream().findFirst().orElseThrow(NOT_FOUND::failure);
    }

    public Receipt request(long owner, String token, JsonNode body) {
        AcademicSupport.fields(body, "scope", "confirm", "receiptId");
        String key = body.path("receiptId").asString("");
        String scope = body.path("scope").asString("");
        if (!valid(key, token) || !Set.of("LEARNING", "ALL_DATA", "ACCOUNT").contains(scope)
                || !body.path("confirm").isBoolean() || !body.path("confirm").booleanValue()) {
            throw VALIDATION_ERROR.failure();
        }
        support.lock(owner);
        if (db.queryForList("""
                SELECT id FROM deletion_request WHERE user_id=? AND request_key=? AND scope=? AND receipt_token_digest=?
                """, Long.class, owner, key, scope, digest(token)).isEmpty()) {
            accept(owner, scope, null, key, token);
        }
        return receipt(key, token);
    }

    private void accept(long owner, String scope, Long paper, String key, String token) {
        long request;
        try {
            request = support.insert("""
                    INSERT INTO deletion_request(user_id,scope,resource_id,request_key,receipt_token_digest,expires_at)
                    VALUES(?,?,?,?,?,UTC_TIMESTAMP(6)+INTERVAL 30 DAY)
                    """, owner, scope, paper, key, digest(token));
        } catch (DuplicateKeyException conflict) {
            throw IDEMPOTENCY_CONFLICT.failure();
        }
        erasure.apply(owner, scope, paper == null ? 0 : paper, request);
    }

    public Tagged preview(long owner, long paper) {
        support.lock(owner);
        return impact(owner, paper, Instant.now().getEpochSecond() + 300);
    }

    private Tagged impact(long owner, long paper, long until) {
        long revision = papers.get(owner, paper).revision();
        int versions = erasure.count(owner, paper, "paper_version");
        int questions = erasure.count(owner, paper, "question_version");
        int practices = erasure.count(owner, paper, "practice");
        int wrong = erasure.count(owner, paper, "wrong_item");
        int exams = db.queryForObject("SELECT COUNT(*) FROM exam WHERE user_id=? AND review_paper_id=?",
                Integer.class, owner, paper);
        int todos = erasure.targets(owner, paper, "todo") + erasure.targets(owner, paper, "todo_series");
        var data = List.of(owner, paper, revision, until, versions, questions, practices, wrong, exams, todos);
        try {
            var mac = Mac.getInstance("HmacSHA256");
            mac.init(previewKey);
            String token = until + "." + Base64.getUrlEncoder().withoutPadding().encodeToString(
                    mac.doFinal(data.toString().getBytes(StandardCharsets.US_ASCII)));
            return new Tagged(revision, new Preview(Long.toString(paper), token, Instant.ofEpochSecond(until),
                    versions, questions, practices, wrong, exams, todos));
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException(e);
        }
    }

    public void delete(long owner, long paper, String token, String tag) {
        support.lock(owner);
        if (!db.queryForList("""
                SELECT id FROM deletion_request WHERE user_id=? AND scope='PAPER' AND resource_id=? AND receipt_token_digest=?
                """, Long.class, owner, paper, digest(token)).isEmpty()) return;
        if (!token.matches("[0-9]{10}[.][A-Za-z0-9_-]{43}")) throw VALIDATION_ERROR.failure();
        long until = Long.parseLong(token.substring(0, 10));
        var current = impact(owner, paper, until);
        Revision.requireMatch(tag, current.revision);
        if (until <= Instant.now().getEpochSecond() || !MessageDigest.isEqual(
                digest(current.preview.confirmationToken), digest(token))) throw VERSION_CONFLICT.failure();
        accept(owner, "PAPER", paper, UUID.randomUUID().toString(), token);
    }
}
