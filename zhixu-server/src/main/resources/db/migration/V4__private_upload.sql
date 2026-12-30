ALTER TABLE stored_file
    ADD COLUMN purge_reason VARCHAR(40) NULL,
    ADD COLUMN purge_attempts INT UNSIGNED NOT NULL DEFAULT 0,
    ADD COLUMN retry_at DATETIME(6) NULL,
    ADD COLUMN purged_at DATETIME(6) NULL,
    ADD KEY ix_file_retry (status, retry_at, id),
    ADD KEY ix_file_quota (user_id, status, created_at);
