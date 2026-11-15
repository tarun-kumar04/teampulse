ALTER TABLE habit_shares
    ADD COLUMN owner_lifecycle_generation BIGINT NULL
        CHECK (owner_lifecycle_generation IS NULL OR owner_lifecycle_generation > 0);