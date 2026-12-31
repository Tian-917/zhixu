package com.zhixu.file;

import java.sql.*;
import java.util.ArrayList;

import com.zhixu.common.IdempotentCreation;
import com.zhixu.common.web.PageQuery;
import com.zhixu.course.AcademicSupport;
import com.zhixu.file.FileService.Job;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import static com.zhixu.common.UtcTime.instant;
import static com.zhixu.common.web.ApiError.*;

@Service
class JobService {
    enum Status { QUEUED, RUNNING, REVIEW, CONFIRMED, FAILED, CANCELLED }
    record Failure(String code, String message, boolean retryable, Object source) {}

    private static final String SELECT = """
            SELECT j.*,d.id draft_id,f.status='READY' AND f.expires_at>UTC_TIMESTAMP(6) available
            FROM parse_job j JOIN stored_file f ON f.id=j.file_id AND f.user_id=j.user_id
            LEFT JOIN import_draft d ON d.user_id=j.user_id AND d.parse_job_id=j.id AND d.status<>'REMOVED'
            WHERE j.user_id=?
            """;
    private final JdbcTemplate jdbc;
    private final AcademicSupport support;
    private final FileCleanup cleanup;
    private final IdempotentCreation creation;

    JobService(JdbcTemplate jdbc, AcademicSupport support, FileCleanup cleanup, IdempotentCreation creation) {
        this.jdbc = jdbc;
        this.support = support;
        this.cleanup = cleanup;
        this.creation = creation;
    }

    private static Job map(ResultSet r, int index) throws SQLException {
        String code = r.getString("failure_code");
        int attempt = r.getInt("attempt");
        String state = r.getString("status");
        if (!r.getBoolean("available") && !state.equals("CONFIRMED")) state = "CANCELLED";
        Failure failure = !state.equals("FAILED") ? null : new Failure(code, switch (code) {
            case "SCAN_UNSUPPORTED" -> "未提取到文字，请换用文字版文件或手录，暂不支持扫描件识别";
            case "STRUCTURE_LIMIT" -> "文件结构或文字量超限，请拆分后上传";
            case "INVALID_FILE", "ENCRYPTED_FILE" -> "文件损坏或加密，请重新导出";
            case "TIMEOUT" -> "解析超时，已停止。建议拆分文件";
            default -> "解析中断，请稍后重试或改用文本导入";
        }, attempt < ParseWorker.MAX_ATTEMPTS && ("TIMEOUT".equals(code) || "PARSER_ERROR".equals(code)), null);
        return new Job(r.getString("id"), r.getString("file_id"), r.getString("course_id"), state,
                r.getInt("progress_percent"), attempt, state.equals("CANCELLED") ? null : r.getString("draft_id"),
                failure, instant(r, "updated_at"));
    }

    Job byFile(long owner, long file) {
        return jdbc.query(SELECT + " AND j.file_id=?", JobService::map, owner, file)
                .stream().findFirst().orElseThrow(RESOURCE_GONE::failure);
    }

    Job get(long owner, long job) {
        return jdbc.query(SELECT + " AND j.id=?", JobService::map, owner, job)
                .stream().findFirst().orElseThrow(NOT_FOUND::failure);
    }

    PageQuery.Page<Job> list(long owner, Status state, PageQuery page) {
        var cursor = new AcademicSupport.Cursor(owner, "jobs/" + state);
        var args = new ArrayList<Object>();
        args.add(owner);
        String sql = SELECT;
        if (state != null) {
            sql += " AND IF(f.expires_at<=UTC_TIMESTAMP(6) AND j.status<>'CONFIRMED','CANCELLED',j.status)=?";
            args.add(state.name());
        }
        if (page.cursor() != null) {
            sql += " AND j.id<?";
            args.add(cursor.decode(page.cursor()));
        }
        args.add(page.fetchSize());
        return page.page(jdbc.query(sql + " ORDER BY j.id DESC LIMIT ?", JobService::map, args.toArray()),
                job -> cursor.encode(job.id()));
    }

    @Transactional
    public Job retry(long owner, long id, String key) {
        creation.execute(owner, "retryParseJob", key, Long.toString(id), () -> {
            var job = get(owner, id);
            if ("CANCELLED".equals(job.status())) throw RESOURCE_GONE.failure();
            if (job.failure() == null || !job.failure().retryable()) throw PARSE_CONFLICT.failure();
            if (jdbc.update("""
                    UPDATE parse_job SET status='QUEUED',progress_percent=0,failure_code=NULL,available_at=UTC_TIMESTAMP(6)
                    WHERE user_id=? AND id=? AND status='FAILED' AND attempt<?
                    """, owner, id, ParseWorker.MAX_ATTEMPTS) != 1) throw PARSE_CONFLICT.failure();
            return id;
        });
        return get(owner, id);
    }

    @Transactional
    public Job cancel(long owner, long id) {
        support.lock(owner);
        var job = get(owner, id);
        if ("CONFIRMED".equals(job.status())) throw PARSE_CONFLICT.failure();
        cleanup.closeReview(owner, id, false);
        return get(owner, id);
    }
}
