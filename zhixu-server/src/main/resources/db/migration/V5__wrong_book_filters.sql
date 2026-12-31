ALTER TABLE wrong_item
    ADD INDEX ix_wrong_type_frequency (user_id, question_type, wrong_count DESC, last_wrong_at DESC, id DESC),
    ADD INDEX ix_wrong_status_recent (user_id, status, last_wrong_at DESC, id DESC),
    ADD INDEX ix_wrong_course_recent (user_id, course_id, last_wrong_at DESC, id DESC),
    ADD INDEX ix_wrong_paper_recent (user_id, paper_id, last_wrong_at DESC, id DESC),
    ADD INDEX ix_wrong_type_recent (user_id, question_type, last_wrong_at DESC, id DESC);
