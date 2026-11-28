ALTER TABLE challenges
    ADD COLUMN status VARCHAR(16) NOT NULL DEFAULT 'ACTIVE';

ALTER TABLE challenges
    ADD CONSTRAINT challenges_status_check
        CHECK (status IN ('ACTIVE', 'ARCHIVED'));