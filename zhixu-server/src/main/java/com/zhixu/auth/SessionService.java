package com.zhixu.auth;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.Base64;

import com.zhixu.common.web.ApiError;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class SessionService {
    public record Me(String id, String currentSemesterId) {}
    public record Session(long sessionId, Me user) {
        public long owner() {
            return Long.parseLong(user.id());
        }
    }
    public record LoginResult(String accessToken, Instant expiresAt, Me user) {
        @Override
        public String toString() {
            return "LoginResult[redacted]";
        }
    }

    private final JdbcTemplate jdbc;
    private final WechatClient wechat;
    private final SecureRandom random = new SecureRandom();

    public SessionService(JdbcTemplate jdbc, WechatClient wechat) {
        this.jdbc = jdbc;
        this.wechat = wechat;
    }

    // Exchange the single-use code before entering this transaction.
    @Transactional
    public LoginResult issue(String openId) {
        // The unique index serializes simultaneous first logins without resetting account status.
        jdbc.update("""
                INSERT INTO app_user (appid, openid) VALUES (?, ?)
                ON DUPLICATE KEY UPDATE id = id
                """, wechat.appId(), openId);
        var users = jdbc.query("""
                SELECT u.id, m.id FROM app_user u LEFT JOIN semester m ON m.current_owner = u.id
                WHERE u.appid = ? AND u.openid = ? AND u.status = 'ACTIVE'
                """, (row, index) -> new Me(row.getString(1), row.getString(2)), wechat.appId(), openId);
        if (users.isEmpty()) {
            throw ApiError.UNAUTHENTICATED.failure();
        }
        Me user = users.get(0);
        byte[] bytes = new byte[32];
        random.nextBytes(bytes);
        var token = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        var digest = digest(token);
        jdbc.update("""
                INSERT INTO auth_session (user_id, token_digest, expires_at)
                VALUES (?, ?, UTC_TIMESTAMP(6) + INTERVAL 7 DAY)
                """, Long.parseLong(user.id()), digest);
        var expiry = jdbc.queryForObject("SELECT expires_at FROM auth_session WHERE token_digest = ?",
                LocalDateTime.class, digest);
        return new LoginResult(token, expiry.toInstant(ZoneOffset.UTC), user);
    }

    public Session authenticate(String token) {
        var sessions = jdbc.query("""
                SELECT s.id, u.id, m.id FROM auth_session s
                JOIN app_user u ON u.id = s.user_id
                LEFT JOIN semester m ON m.current_owner = u.id
                WHERE s.token_digest = ? AND s.revoked_at IS NULL AND s.expires_at > UTC_TIMESTAMP(6)
                    AND u.status = 'ACTIVE' AND u.appid = ?
                """, (row, index) -> new Session(row.getLong(1), new Me(row.getString(2), row.getString(3))),
                digest(token), wechat.appId());
        if (sessions.isEmpty()) {
            throw ApiError.UNAUTHENTICATED.failure();
        }
        return sessions.get(0);
    }

    public void logout(Session session) {
        jdbc.update("""
                UPDATE auth_session SET revoked_at = UTC_TIMESTAMP(6)
                WHERE id = ? AND user_id = ? AND revoked_at IS NULL
                """, session.sessionId(), session.owner());
    }

    private static byte[] digest(String token) {
        try {
            return MessageDigest.getInstance("SHA-256").digest(token.getBytes(StandardCharsets.US_ASCII));
        } catch (NoSuchAlgorithmException unavailable) {
            throw new IllegalStateException(unavailable);
        }
    }
}
