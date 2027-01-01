-- A historical source identifier survives removal of the wrong-book entry.
-- Never retarget an old retry to a re-created entry for the same question.
ALTER TABLE practice ADD COLUMN source_wrong_id BIGINT NULL;
ALTER TABLE todo ADD COLUMN updated_at DATETIME(6) NOT NULL
    DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6);
