package com.zhixu.parser;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
@EnableScheduling
public class TextDraftCleanup {
    private final JdbcTemplate jdbc;

    TextDraftCleanup(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    // Expired drafts are already unreadable. Reclaim their content in bounded batches after downtime.
    @Scheduled(fixedDelayString = "PT5M", initialDelayString = "PT1M")
    public void purgeExpired() {
        jdbc.update("""
                UPDATE import_draft SET status='REMOVED',title='removed',source_excerpt=NULL,candidates=NULL,expires_at=NULL,
                    revision=revision+1 WHERE status='REVIEW' AND expires_at<=UTC_TIMESTAMP(6)
                    AND source_type='TEXT' ORDER BY expires_at,id LIMIT 100
                """);
    }
}
