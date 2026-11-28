ALTER TABLE habit_shares
    ADD COLUMN share_sequence BIGINT GENERATED ALWAYS AS IDENTITY UNIQUE;

CREATE INDEX habit_shares_active_team_sequence_idx
    ON habit_shares (team_id, share_sequence)
    WHERE revoked_at IS NULL;