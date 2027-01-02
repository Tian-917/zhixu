ALTER TABLE auth_session ADD KEY ix_session_expiry (expires_at);

ALTER TABLE deletion_request
    DROP CHECK ck_deletion_state,
    ADD COLUMN resource_id BIGINT NULL,
    ADD COLUMN retry_at DATETIME(6) NULL,
    ADD KEY ix_deletion_retry (status, retry_at, id),
    ADD KEY ix_deletion_expiry (status, expires_at),
    ADD CONSTRAINT ck_privacy_scope CHECK (
        (scope IN ('PAPER','FILE','DRAFT') AND resource_id IS NOT NULL)
        OR (scope IN ('LEARNING', 'ALL_DATA', 'ACCOUNT') AND resource_id IS NULL)),
    ADD CONSTRAINT ck_privacy_status CHECK (status IN ('PENDING','RUNNING','DONE','FAILED'));

ALTER TABLE import_draft
    DROP CHECK ck_draft_source,
    ADD CONSTRAINT ck_privacy_source CHECK ((source_type='TEXT' AND parse_job_id IS NULL)
        OR (source_type='FILE' AND (parse_job_id IS NOT NULL OR status='REMOVED')));

-- Transactional outbox. Never publish object names or addresses in a receipt.
CREATE TABLE deletion_object (
    request_id BIGINT NOT NULL,
    object_key CHAR(36) NOT NULL,
    PRIMARY KEY (request_id, object_key),
    FOREIGN KEY (request_id) REFERENCES deletion_request (id)
) ENGINE=InnoDB;
