-- Preserve the individual archive state of every child when hiding a semester.
ALTER TABLE semester ADD COLUMN archived BOOLEAN NOT NULL DEFAULT FALSE,
    ADD CONSTRAINT ck_semester_archive CHECK (archived IN (0, 1) AND NOT (archived AND is_current));
