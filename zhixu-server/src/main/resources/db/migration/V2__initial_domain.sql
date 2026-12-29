-- 知序首发业务基线。V1 已在第 06 步执行。
-- 所有业务外键使用立即限制，由服务按依赖顺序在事务中清理。
CREATE TABLE app_user (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    appid VARCHAR(64) COLLATE utf8mb4_bin NULL,
    openid VARCHAR(128) COLLATE utf8mb4_bin NULL,
    status VARCHAR(16) COLLATE utf8mb4_bin NOT NULL DEFAULT 'ACTIVE',
    created_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    UNIQUE KEY uq_user_wechat (appid, openid),
    CONSTRAINT ck_user_identity CHECK (
        (status IN ('ACTIVE', 'CLOSING') AND appid IS NOT NULL AND openid IS NOT NULL)
        OR (status = 'CLOSED' AND appid IS NULL AND openid IS NULL))
) ENGINE = InnoDB DEFAULT CHARACTER SET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;

CREATE TABLE auth_session (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    user_id BIGINT NOT NULL,
    token_digest BINARY(32) NOT NULL,
    created_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    expires_at DATETIME(6) NOT NULL,
    revoked_at DATETIME(6) NULL,
    UNIQUE KEY uq_session_token (token_digest),
    KEY ix_session_owner_expiry (user_id, expires_at),
    FOREIGN KEY (user_id) REFERENCES app_user (id)
) ENGINE = InnoDB DEFAULT CHARACTER SET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;

CREATE TABLE semester (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    user_id BIGINT NOT NULL,
    name VARCHAR(100) NOT NULL,
    first_monday DATE NOT NULL,
    total_weeks TINYINT UNSIGNED NOT NULL,
    is_current BOOLEAN NOT NULL DEFAULT FALSE,
    current_owner BIGINT GENERATED ALWAYS AS (CASE WHEN is_current = 1 THEN user_id END) VIRTUAL,
    revision INT UNSIGNED NOT NULL DEFAULT 1,
    created_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    updated_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6),
    UNIQUE KEY uq_semester_owner (user_id, id),
    UNIQUE KEY uq_semester_current (current_owner),
    KEY ix_semester_page (user_id, first_monday DESC, id DESC),
    FOREIGN KEY (user_id) REFERENCES app_user (id),
    CONSTRAINT ck_semester_calendar CHECK (WEEKDAY(first_monday) = 0 AND total_weeks BETWEEN 1 AND 30
        AND is_current IN (0, 1))
) ENGINE = InnoDB DEFAULT CHARACTER SET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;

CREATE TABLE lesson_slot (
    user_id BIGINT NOT NULL,
    semester_id BIGINT NOT NULL,
    slot_no TINYINT UNSIGNED NOT NULL,
    starts_at TIME NOT NULL,
    ends_at TIME NOT NULL,
    PRIMARY KEY (user_id, semester_id, slot_no),
    FOREIGN KEY (user_id, semester_id) REFERENCES semester (user_id, id),
    CONSTRAINT ck_slot_time CHECK (slot_no BETWEEN 1 AND 30
        AND starts_at >= '00:00:00' AND starts_at < ends_at AND ends_at < '24:00:00')
) ENGINE = InnoDB DEFAULT CHARACTER SET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;

CREATE TABLE course (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    user_id BIGINT NOT NULL,
    semester_id BIGINT NOT NULL,
    name VARCHAR(100) NOT NULL,
    teacher VARCHAR(100) NULL,
    color CHAR(7) NULL,
    location VARCHAR(200) NULL,
    archived_at DATETIME(6) NULL,
    revision INT UNSIGNED NOT NULL DEFAULT 1,
    created_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    updated_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6),
    UNIQUE KEY uq_course_owner (user_id, id),
    UNIQUE KEY uq_course_semester (user_id, semester_id, id),
    KEY ix_course_page (user_id, semester_id, archived_at, id),
    KEY ix_course_owner_page (user_id, archived_at, id),
    FOREIGN KEY (user_id, semester_id) REFERENCES semester (user_id, id)
) ENGINE = InnoDB DEFAULT CHARACTER SET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;

CREATE TABLE schedule (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    user_id BIGINT NOT NULL,
    semester_id BIGINT NOT NULL,
    course_id BIGINT NOT NULL,
    weekday TINYINT UNSIGNED NOT NULL,
    start_slot TINYINT UNSIGNED NOT NULL,
    end_slot TINYINT UNSIGNED NOT NULL,
    start_week TINYINT UNSIGNED NOT NULL,
    end_week TINYINT UNSIGNED NOT NULL,
    week_pattern VARCHAR(4) COLLATE utf8mb4_bin NOT NULL DEFAULT 'ALL',
    location VARCHAR(200) NULL,
    revision INT UNSIGNED NOT NULL DEFAULT 1,
    UNIQUE KEY uq_schedule_owner (user_id, id),
    KEY ix_schedule_week (user_id, semester_id, weekday, start_slot, id),
    FOREIGN KEY (user_id, semester_id, course_id) REFERENCES course (user_id, semester_id, id),
    FOREIGN KEY (user_id, semester_id, start_slot) REFERENCES lesson_slot (user_id, semester_id, slot_no),
    FOREIGN KEY (user_id, semester_id, end_slot) REFERENCES lesson_slot (user_id, semester_id, slot_no),
    CONSTRAINT ck_schedule_range CHECK (weekday BETWEEN 1 AND 7 AND start_slot <= end_slot
        AND start_week BETWEEN 1 AND 30 AND end_week BETWEEN start_week AND 30
        AND week_pattern IN ('ALL', 'ODD', 'EVEN'))
) ENGINE = InnoDB DEFAULT CHARACTER SET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;

CREATE TABLE paper (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    user_id BIGINT NOT NULL,
    course_id BIGINT NOT NULL,
    title VARCHAR(160) NOT NULL,
    current_version_id BIGINT NULL,
    archived_at DATETIME(6) NULL,
    revision INT UNSIGNED NOT NULL DEFAULT 1,
    created_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    updated_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6),
    UNIQUE KEY uq_paper_owner (user_id, id),
    UNIQUE KEY uq_paper_course (user_id, course_id, id),
    KEY ix_paper_page (user_id, updated_at DESC, id DESC),
    KEY ix_paper_course_page (user_id, course_id, updated_at DESC, id DESC),
    FOREIGN KEY (user_id, course_id) REFERENCES course (user_id, id)
) ENGINE = InnoDB DEFAULT CHARACTER SET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;

CREATE TABLE paper_version (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    user_id BIGINT NOT NULL,
    paper_id BIGINT NOT NULL,
    version_no INT UNSIGNED NOT NULL,
    title VARCHAR(160) NOT NULL,
    instructions TEXT NULL,
    published_at DATETIME(6) NULL,
    draft_marker TINYINT GENERATED ALWAYS AS (CASE WHEN published_at IS NULL THEN 1 END) VIRTUAL,
    revision INT UNSIGNED NOT NULL DEFAULT 1,
    created_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    UNIQUE KEY uq_version_paper (user_id, paper_id, id),
    UNIQUE KEY uq_version_number (user_id, paper_id, version_no),
    UNIQUE KEY uq_version_draft (user_id, paper_id, draft_marker),
    FOREIGN KEY (user_id, paper_id) REFERENCES paper (user_id, id),
    CONSTRAINT ck_version_number CHECK (version_no >= 1)
) ENGINE = InnoDB DEFAULT CHARACTER SET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;

ALTER TABLE paper ADD CONSTRAINT fk_paper_current_version
    FOREIGN KEY (user_id, id, current_version_id) REFERENCES paper_version (user_id, paper_id, id);

CREATE TABLE question_version (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    user_id BIGINT NOT NULL,
    paper_id BIGINT NOT NULL,
    paper_version_id BIGINT NOT NULL,
    position INT UNSIGNED NOT NULL,
    question_type VARCHAR(16) COLLATE utf8mb4_bin NOT NULL,
    stem TEXT NOT NULL,
    max_score DECIMAL(7,2) NOT NULL,
    reference_answer JSON NULL,
    auto_rule VARCHAR(16) COLLATE utf8mb4_bin NULL,
    explanation TEXT NULL,
    source_location JSON NULL,
    UNIQUE KEY uq_question_owner (user_id, id),
    UNIQUE KEY uq_question_version (user_id, paper_id, paper_version_id, id),
    UNIQUE KEY uq_question_position (user_id, paper_id, paper_version_id, position),
    FOREIGN KEY (user_id, paper_id, paper_version_id) REFERENCES paper_version (user_id, paper_id, id),
    CONSTRAINT ck_question_structure CHECK (position >= 1 AND max_score > 0
        AND question_type IN ('SINGLE', 'MULTIPLE', 'TRUE_FALSE', 'FILL', 'SHORT', 'CALCULATION', 'ESSAY')
        AND (auto_rule IS NULL OR (reference_answer IS NOT NULL AND (
            (question_type IN ('SINGLE', 'TRUE_FALSE') AND auto_rule = 'EXACT')
            OR (question_type = 'MULTIPLE' AND auto_rule = 'SET_EQUAL')
            OR (question_type = 'FILL' AND auto_rule = 'EXACT')))))
) ENGINE = InnoDB DEFAULT CHARACTER SET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;

CREATE TABLE question_option (
    user_id BIGINT NOT NULL,
    question_version_id BIGINT NOT NULL,
    option_key VARCHAR(32) COLLATE utf8mb4_bin NOT NULL,
    position SMALLINT UNSIGNED NOT NULL,
    body TEXT NOT NULL,
    PRIMARY KEY (user_id, question_version_id, option_key),
    UNIQUE KEY uq_option_position (user_id, question_version_id, position),
    FOREIGN KEY (user_id, question_version_id) REFERENCES question_version (user_id, id),
    CONSTRAINT ck_option_position CHECK (position >= 1)
) ENGINE = InnoDB DEFAULT CHARACTER SET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;

CREATE TABLE exam (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    user_id BIGINT NOT NULL,
    course_id BIGINT NULL,
    review_paper_id BIGINT NULL,
    title VARCHAR(160) NOT NULL,
    starts_at DATETIME(6) NOT NULL,
    ends_at DATETIME(6) NOT NULL,
    location VARCHAR(200) NULL,
    seat VARCHAR(60) NULL,
    note TEXT NULL,
    cancelled_at DATETIME(6) NULL,
    revision INT UNSIGNED NOT NULL DEFAULT 1,
    UNIQUE KEY uq_exam_owner (user_id, id),
    KEY ix_exam_page (user_id, starts_at, id),
    KEY ix_exam_course_page (user_id, course_id, starts_at, id),
    FOREIGN KEY (user_id) REFERENCES app_user (id),
    FOREIGN KEY (user_id, course_id) REFERENCES course (user_id, id),
    FOREIGN KEY (user_id, course_id, review_paper_id) REFERENCES paper (user_id, course_id, id),
    CONSTRAINT ck_exam_interval CHECK (starts_at < ends_at),
    CONSTRAINT ck_exam_review_course CHECK (course_id IS NOT NULL OR review_paper_id IS NULL)
) ENGINE = InnoDB DEFAULT CHARACTER SET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;

CREATE TABLE stored_file (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    user_id BIGINT NOT NULL,
    object_key VARCHAR(255) COLLATE utf8mb4_bin NOT NULL,
    original_name VARCHAR(255) NOT NULL,
    media_type VARCHAR(8) COLLATE utf8mb4_bin NOT NULL,
    size_bytes BIGINT UNSIGNED NULL,
    status VARCHAR(16) COLLATE utf8mb4_bin NOT NULL DEFAULT 'UPLOADING',
    expires_at DATETIME(6) NOT NULL,
    created_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    UNIQUE KEY uq_file_owner (user_id, id),
    UNIQUE KEY uq_file_object (object_key),
    KEY ix_file_cleanup (status, expires_at, id),
    FOREIGN KEY (user_id) REFERENCES app_user (id),
    CONSTRAINT ck_file_state CHECK (media_type IN ('PDF', 'DOCX')
        AND status IN ('UPLOADING', 'READY', 'PURGE_PENDING', 'PURGED')
        AND (status <> 'READY' OR (size_bytes IS NOT NULL AND size_bytes > 0)))
) ENGINE = InnoDB DEFAULT CHARACTER SET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;

CREATE TABLE parse_job (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    user_id BIGINT NOT NULL,
    file_id BIGINT NOT NULL,
    course_id BIGINT NOT NULL,
    status VARCHAR(16) COLLATE utf8mb4_bin NOT NULL DEFAULT 'QUEUED',
    attempt INT UNSIGNED NOT NULL DEFAULT 0,
    available_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    lease_token BINARY(16) NULL,
    lease_until DATETIME(6) NULL,
    progress_percent TINYINT UNSIGNED NOT NULL DEFAULT 0,
    failure_code VARCHAR(64) NULL,
    created_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    updated_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6),
    UNIQUE KEY uq_job_context (user_id, course_id, id),
    UNIQUE KEY uq_job_file (user_id, file_id),
    KEY ix_job_claim (status, available_at, id),
    KEY ix_job_lease (status, lease_until, id),
    KEY ix_job_page (user_id, created_at DESC, id DESC),
    FOREIGN KEY (user_id, file_id) REFERENCES stored_file (user_id, id),
    FOREIGN KEY (user_id, course_id) REFERENCES course (user_id, id),
    CONSTRAINT ck_job_state CHECK (progress_percent <= 100
        AND ((status = 'RUNNING' AND lease_token IS NOT NULL AND lease_until IS NOT NULL)
        OR (status IN ('QUEUED', 'REVIEW', 'CONFIRMED', 'FAILED', 'CANCELLED')
            AND lease_token IS NULL AND lease_until IS NULL)))
) ENGINE = InnoDB DEFAULT CHARACTER SET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;

CREATE TABLE import_draft (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    user_id BIGINT NOT NULL,
    course_id BIGINT NOT NULL,
    parse_job_id BIGINT NULL,
    paper_id BIGINT NULL,
    source_type VARCHAR(8) COLLATE utf8mb4_bin NOT NULL,
    status VARCHAR(16) COLLATE utf8mb4_bin NOT NULL DEFAULT 'REVIEW',
    title VARCHAR(160) NOT NULL,
    source_excerpt MEDIUMTEXT NULL,
    candidates JSON NULL,
    revision INT UNSIGNED NOT NULL DEFAULT 1,
    expires_at DATETIME(6) NULL,
    created_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    updated_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6),
    UNIQUE KEY uq_draft_owner (user_id, id),
    UNIQUE KEY uq_draft_job (user_id, parse_job_id),
    UNIQUE KEY uq_draft_paper (user_id, paper_id),
    KEY ix_draft_page (user_id, updated_at DESC, id DESC),
    KEY ix_draft_expiry (status, expires_at, id),
    FOREIGN KEY (user_id, course_id) REFERENCES course (user_id, id),
    FOREIGN KEY (user_id, course_id, parse_job_id) REFERENCES parse_job (user_id, course_id, id),
    FOREIGN KEY (user_id, course_id, paper_id) REFERENCES paper (user_id, course_id, id),
    CONSTRAINT ck_draft_source CHECK ((source_type = 'TEXT' AND parse_job_id IS NULL)
        OR (source_type = 'FILE' AND parse_job_id IS NOT NULL)),
    CONSTRAINT ck_draft_state CHECK ((status = 'REVIEW' AND paper_id IS NULL AND candidates IS NOT NULL
        AND expires_at IS NOT NULL)
        OR (status = 'CONFIRMED' AND paper_id IS NOT NULL AND candidates IS NULL)
        OR (status = 'REMOVED' AND paper_id IS NULL AND candidates IS NULL))
) ENGINE = InnoDB DEFAULT CHARACTER SET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;

CREATE TABLE practice (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    user_id BIGINT NOT NULL,
    course_id BIGINT NOT NULL,
    paper_id BIGINT NOT NULL,
    paper_version_id BIGINT NOT NULL,
    mode VARCHAR(16) COLLATE utf8mb4_bin NOT NULL,
    status VARCHAR(12) COLLATE utf8mb4_bin NOT NULL DEFAULT 'IN_PROGRESS',
    current_position INT UNSIGNED NOT NULL DEFAULT 1,
    revision INT UNSIGNED NOT NULL DEFAULT 1,
    started_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    updated_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6),
    UNIQUE KEY uq_practice_owner (user_id, id),
    UNIQUE KEY uq_practice_version (user_id, id, paper_id, paper_version_id),
    KEY ix_practice_page (user_id, updated_at DESC, id DESC),
    KEY ix_practice_status_page (user_id, status, updated_at DESC, id DESC),
    KEY ix_practice_course_page (user_id, course_id, updated_at DESC, id DESC),
    KEY ix_practice_paper_page (user_id, paper_id, updated_at DESC, id DESC),
    FOREIGN KEY (user_id, course_id, paper_id) REFERENCES paper (user_id, course_id, id),
    FOREIGN KEY (user_id, paper_id, paper_version_id) REFERENCES paper_version (user_id, paper_id, id),
    CONSTRAINT ck_practice_state CHECK (mode IN ('ORDERED', 'RANDOM', 'BY_TYPE', 'WRONG_RETRY')
        AND status IN ('IN_PROGRESS', 'SUBMITTED') AND current_position >= 1)
) ENGINE = InnoDB DEFAULT CHARACTER SET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;

CREATE TABLE practice_item (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    user_id BIGINT NOT NULL,
    practice_id BIGINT NOT NULL,
    paper_id BIGINT NOT NULL,
    paper_version_id BIGINT NOT NULL,
    question_version_id BIGINT NOT NULL,
    position INT UNSIGNED NOT NULL,
    UNIQUE KEY uq_item_practice (user_id, practice_id, id),
    UNIQUE KEY uq_item_question (user_id, practice_id, question_version_id),
    UNIQUE KEY uq_item_question_context (user_id, practice_id, id, question_version_id),
    UNIQUE KEY uq_item_position (user_id, practice_id, position),
    KEY ix_item_history (user_id, question_version_id, id DESC),
    FOREIGN KEY (user_id, practice_id, paper_id, paper_version_id)
        REFERENCES practice (user_id, id, paper_id, paper_version_id),
    FOREIGN KEY (user_id, paper_id, paper_version_id, question_version_id)
        REFERENCES question_version (user_id, paper_id, paper_version_id, id),
    CONSTRAINT ck_item_position CHECK (position >= 1)
) ENGINE = InnoDB DEFAULT CHARACTER SET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;

CREATE TABLE answer (
    user_id BIGINT NOT NULL,
    practice_id BIGINT NOT NULL,
    practice_item_id BIGINT NOT NULL,
    payload JSON NULL,
    revision INT UNSIGNED NOT NULL,
    updated_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6),
    PRIMARY KEY (user_id, practice_item_id),
    FOREIGN KEY (user_id, practice_id, practice_item_id)
        REFERENCES practice_item (user_id, practice_id, id),
    CONSTRAINT ck_answer_revision CHECK (revision >= 1)
) ENGINE = InnoDB DEFAULT CHARACTER SET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;

CREATE TABLE submission (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    user_id BIGINT NOT NULL,
    practice_id BIGINT NOT NULL,
    request_key VARCHAR(80) COLLATE utf8mb4_bin NOT NULL,
    submitted_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    UNIQUE KEY uq_submission_practice (user_id, practice_id),
    KEY ix_submission_time (user_id, submitted_at DESC, id DESC),
    FOREIGN KEY (user_id, practice_id) REFERENCES practice (user_id, id)
) ENGINE = InnoDB DEFAULT CHARACTER SET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;

CREATE TABLE grade (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    user_id BIGINT NOT NULL,
    practice_id BIGINT NOT NULL,
    practice_item_id BIGINT NOT NULL,
    status VARCHAR(16) COLLATE utf8mb4_bin NOT NULL,
    score DECIMAL(7,2) NULL,
    revision INT UNSIGNED NOT NULL DEFAULT 1,
    updated_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6),
    UNIQUE KEY uq_grade_owner (user_id, id),
    UNIQUE KEY uq_grade_item (user_id, practice_id, practice_item_id),
    FOREIGN KEY (user_id, practice_id) REFERENCES submission (user_id, practice_id),
    FOREIGN KEY (user_id, practice_id, practice_item_id) REFERENCES practice_item (user_id, practice_id, id),
    CONSTRAINT ck_grade_state CHECK ((status = 'PENDING_SELF' AND score IS NULL)
        OR (status IN ('AUTO', 'SELF') AND score IS NOT NULL AND score >= 0)
        OR (status = 'UNANSWERED' AND score IS NOT NULL AND score = 0))
) ENGINE = InnoDB DEFAULT CHARACTER SET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;

CREATE TABLE wrong_item (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    user_id BIGINT NOT NULL,
    course_id BIGINT NOT NULL,
    paper_id BIGINT NOT NULL,
    paper_version_id BIGINT NOT NULL,
    question_version_id BIGINT NOT NULL,
    question_type VARCHAR(16) COLLATE utf8mb4_bin NOT NULL,
    status VARCHAR(12) COLLATE utf8mb4_bin NOT NULL DEFAULT 'LEARNING',
    wrong_count INT UNSIGNED NOT NULL,
    last_wrong_at DATETIME(6) NOT NULL,
    note TEXT NULL,
    revision INT UNSIGNED NOT NULL DEFAULT 1,
    UNIQUE KEY uq_wrong_owner (user_id, id),
    UNIQUE KEY uq_wrong_course (user_id, course_id, id),
    UNIQUE KEY uq_wrong_question (user_id, question_version_id),
    UNIQUE KEY uq_wrong_context (user_id, question_version_id, id),
    KEY ix_wrong_frequency (user_id, wrong_count DESC, last_wrong_at DESC, id DESC),
    KEY ix_wrong_recent (user_id, last_wrong_at DESC, id DESC),
    KEY ix_wrong_status_frequency (user_id, status, wrong_count DESC, last_wrong_at DESC, id DESC),
    KEY ix_wrong_course_frequency (user_id, course_id, wrong_count DESC, last_wrong_at DESC, id DESC),
    KEY ix_wrong_paper_frequency (user_id, paper_id, wrong_count DESC, last_wrong_at DESC, id DESC),
    FOREIGN KEY (user_id, course_id, paper_id) REFERENCES paper (user_id, course_id, id),
    FOREIGN KEY (user_id, paper_id, paper_version_id, question_version_id)
        REFERENCES question_version (user_id, paper_id, paper_version_id, id),
    CONSTRAINT ck_wrong_state CHECK (wrong_count > 0 AND status IN ('LEARNING', 'MASTERED')
        AND question_type IN ('SINGLE', 'MULTIPLE', 'TRUE_FALSE', 'FILL', 'SHORT', 'CALCULATION', 'ESSAY'))
) ENGINE = InnoDB DEFAULT CHARACTER SET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;

CREATE TABLE wrong_occurrence (
    user_id BIGINT NOT NULL,
    practice_id BIGINT NOT NULL,
    practice_item_id BIGINT NOT NULL,
    question_version_id BIGINT NOT NULL,
    wrong_item_id BIGINT NOT NULL,
    occurred_at DATETIME(6) NOT NULL,
    PRIMARY KEY (user_id, practice_item_id),
    KEY ix_occurrence_recent (user_id, question_version_id, wrong_item_id, occurred_at DESC),
    FOREIGN KEY (user_id, question_version_id, wrong_item_id)
        REFERENCES wrong_item (user_id, question_version_id, id),
    FOREIGN KEY (user_id, practice_id, practice_item_id) REFERENCES grade (user_id, practice_id, practice_item_id),
    FOREIGN KEY (user_id, practice_id, practice_item_id, question_version_id)
        REFERENCES practice_item (user_id, practice_id, id, question_version_id)
) ENGINE = InnoDB DEFAULT CHARACTER SET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;

CREATE TABLE todo_series (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    user_id BIGINT NOT NULL,
    course_id BIGINT NULL,
    paper_id BIGINT NULL,
    wrong_item_id BIGINT NULL,
    title VARCHAR(160) NOT NULL,
    note TEXT NULL,
    priority VARCHAR(8) COLLATE utf8mb4_bin NOT NULL DEFAULT 'NORMAL',
    first_due_local DATETIME NOT NULL,
    last_day DATE NULL,
    disabled_at DATETIME(6) NULL,
    revision INT UNSIGNED NOT NULL DEFAULT 1,
    UNIQUE KEY uq_series_owner (user_id, id),
    FOREIGN KEY (user_id) REFERENCES app_user (id),
    FOREIGN KEY (user_id, course_id) REFERENCES course (user_id, id),
    FOREIGN KEY (user_id, course_id, paper_id) REFERENCES paper (user_id, course_id, id),
    FOREIGN KEY (user_id, course_id, wrong_item_id) REFERENCES wrong_item (user_id, course_id, id),
    CONSTRAINT ck_series_target CHECK ((course_id IS NOT NULL OR (paper_id IS NULL AND wrong_item_id IS NULL))
        AND (paper_id IS NULL OR wrong_item_id IS NULL)),
    CONSTRAINT ck_series_rule CHECK (priority IN ('LOW', 'NORMAL', 'HIGH')
        AND (last_day IS NULL OR last_day >= DATE(first_due_local)))
) ENGINE = InnoDB DEFAULT CHARACTER SET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;

CREATE TABLE todo (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    user_id BIGINT NOT NULL,
    course_id BIGINT NULL,
    paper_id BIGINT NULL,
    wrong_item_id BIGINT NULL,
    series_id BIGINT NULL,
    occurrence_at DATETIME(6) NULL,
    title VARCHAR(160) NOT NULL,
    note TEXT NULL,
    priority VARCHAR(8) COLLATE utf8mb4_bin NOT NULL DEFAULT 'NORMAL',
    due_at DATETIME(6) NULL,
    completed_at DATETIME(6) NULL,
    removed_at DATETIME(6) NULL,
    revision INT UNSIGNED NOT NULL DEFAULT 1,
    UNIQUE KEY uq_todo_owner (user_id, id),
    UNIQUE KEY uq_todo_instance (user_id, series_id, occurrence_at),
    KEY ix_todo_page (user_id, removed_at, completed_at, due_at, id),
    KEY ix_todo_course_page (user_id, course_id, removed_at, completed_at, due_at, id),
    FOREIGN KEY (user_id) REFERENCES app_user (id),
    FOREIGN KEY (user_id, course_id) REFERENCES course (user_id, id),
    FOREIGN KEY (user_id, course_id, paper_id) REFERENCES paper (user_id, course_id, id),
    FOREIGN KEY (user_id, course_id, wrong_item_id) REFERENCES wrong_item (user_id, course_id, id),
    FOREIGN KEY (user_id, series_id) REFERENCES todo_series (user_id, id),
    CONSTRAINT ck_todo_target CHECK ((course_id IS NOT NULL OR (paper_id IS NULL AND wrong_item_id IS NULL))
        AND (paper_id IS NULL OR wrong_item_id IS NULL)),
    CONSTRAINT ck_todo_instance CHECK ((series_id IS NULL) = (occurrence_at IS NULL)
        AND priority IN ('LOW', 'NORMAL', 'HIGH'))
) ENGINE = InnoDB DEFAULT CHARACTER SET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;

CREATE TABLE local_import_batch (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    user_id BIGINT NOT NULL,
    dataset_key VARCHAR(80) COLLATE utf8mb4_bin NOT NULL,
    status VARCHAR(12) COLLATE utf8mb4_bin NOT NULL DEFAULT 'PREVIEW',
    normalized_payload JSON NULL,
    resolution JSON NULL,
    revision INT UNSIGNED NOT NULL DEFAULT 1,
    created_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    expires_at DATETIME(6) NOT NULL,
    UNIQUE KEY uq_import_owner (user_id, id),
    KEY ix_import_expiry (status, expires_at, id),
    FOREIGN KEY (user_id) REFERENCES app_user (id),
    CONSTRAINT ck_import_state CHECK ((status = 'PREVIEW' AND normalized_payload IS NOT NULL)
        OR (status IN ('CONFIRMED', 'EXPIRED') AND normalized_payload IS NULL))
) ENGINE = InnoDB DEFAULT CHARACTER SET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;

CREATE TABLE local_import_mapping (
    user_id BIGINT NOT NULL,
    dataset_key VARCHAR(80) COLLATE utf8mb4_bin NOT NULL,
    entity_type VARCHAR(12) COLLATE utf8mb4_bin NOT NULL,
    legacy_id VARCHAR(100) COLLATE utf8mb4_bin NOT NULL,
    target_id BIGINT NULL,
    PRIMARY KEY (user_id, dataset_key, entity_type, legacy_id),
    FOREIGN KEY (user_id) REFERENCES app_user (id),
    CONSTRAINT ck_import_entity CHECK (entity_type IN ('SEMESTER', 'COURSE', 'SCHEDULE', 'EXAM', 'TODO'))
) ENGINE = InnoDB DEFAULT CHARACTER SET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;

CREATE TABLE deletion_request (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    user_id BIGINT NOT NULL,
    scope VARCHAR(16) COLLATE utf8mb4_bin NOT NULL,
    status VARCHAR(12) COLLATE utf8mb4_bin NOT NULL DEFAULT 'PENDING',
    receipt_token_digest BINARY(32) NOT NULL,
    request_key CHAR(36) COLLATE utf8mb4_bin NOT NULL,
    expires_at DATETIME(6) NOT NULL,
    created_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    finished_at DATETIME(6) NULL,
    UNIQUE KEY uq_deletion_receipt (receipt_token_digest),
    UNIQUE KEY uq_deletion_request (request_key),
    KEY ix_deletion_work (status, created_at, id),
    FOREIGN KEY (user_id) REFERENCES app_user (id),
    CONSTRAINT ck_deletion_state CHECK (scope IN ('LEARNING', 'ALL_DATA', 'ACCOUNT')
        AND status IN ('PENDING', 'RUNNING', 'DONE', 'FAILED'))
) ENGINE = InnoDB DEFAULT CHARACTER SET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;

CREATE TABLE idempotency_record (
    user_id BIGINT NOT NULL,
    operation VARCHAR(48) COLLATE utf8mb4_bin NOT NULL,
    request_key VARCHAR(80) COLLATE utf8mb4_bin NOT NULL,
    input_digest BINARY(32) NOT NULL,
    resource_id BIGINT NOT NULL,
    expires_at DATETIME(6) NOT NULL,
    PRIMARY KEY (user_id, operation, request_key),
    KEY ix_idempotency_expiry (expires_at),
    FOREIGN KEY (user_id) REFERENCES app_user (id)
) ENGINE = InnoDB DEFAULT CHARACTER SET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;