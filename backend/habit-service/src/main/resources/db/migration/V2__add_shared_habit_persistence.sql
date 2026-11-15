ALTER TABLE habits
    DROP CONSTRAINT habits_private_visibility,
    DROP COLUMN visibility,
    ADD COLUMN aggregate_version BIGINT NOT NULL DEFAULT 1;

CREATE TABLE habit_shares (
    share_id UUID PRIMARY KEY,
    habit_id UUID NOT NULL REFERENCES habits(habit_id) ON DELETE CASCADE,
    team_id UUID NOT NULL,
    owner_membership_version BIGINT NOT NULL CHECK (owner_membership_version >= 0),
    granted_at TIMESTAMPTZ NOT NULL,
    updated_at TIMESTAMPTZ NOT NULL,
    revoked_at TIMESTAMPTZ NULL,
    revoked_by_employee_id UUID NULL
);

CREATE UNIQUE INDEX habit_shares_one_active_team_uq
    ON habit_shares (habit_id, team_id)
    WHERE revoked_at IS NULL;

CREATE INDEX habit_shares_active_team_idx
    ON habit_shares (team_id, updated_at DESC, habit_id ASC)
    WHERE revoked_at IS NULL;

CREATE INDEX habit_shares_habit_revoked_idx
    ON habit_shares (habit_id, revoked_at);

CREATE TABLE habit_share_fields (
    share_id UUID NOT NULL REFERENCES habit_shares(share_id) ON DELETE CASCADE,
    field_name VARCHAR(32) NOT NULL
        CHECK (field_name IN ('TITLE', 'ACTIVITY_TYPE', 'CADENCE')),
    CONSTRAINT habit_share_fields_pk PRIMARY KEY (share_id, field_name)
);

CREATE FUNCTION enforce_active_share_has_fields() RETURNS trigger AS $$
BEGIN
    IF NEW.revoked_at IS NULL AND NOT EXISTS (
        SELECT 1 FROM habit_share_fields WHERE share_id = NEW.share_id
    ) THEN
        RAISE EXCEPTION 'active habit shares must contain at least one field';
    END IF;
    RETURN NULL;
END;
$$ LANGUAGE plpgsql;

CREATE CONSTRAINT TRIGGER habit_shares_require_fields
    AFTER INSERT OR UPDATE ON habit_shares
    DEFERRABLE INITIALLY DEFERRED
    FOR EACH ROW EXECUTE FUNCTION enforce_active_share_has_fields();

CREATE TABLE outbox_events (
    event_id UUID PRIMARY KEY,
    aggregate_type VARCHAR(64) NOT NULL,
    aggregate_id UUID NOT NULL,
    aggregate_version BIGINT NOT NULL,
    event_type VARCHAR(128) NOT NULL,
    event_version INTEGER NOT NULL,
    correlation_id UUID NOT NULL,
    occurred_at TIMESTAMPTZ NOT NULL,
    payload JSONB NOT NULL,
    published_at TIMESTAMPTZ NULL,
    CONSTRAINT outbox_aggregate_event_uq
        UNIQUE (aggregate_type, aggregate_id, aggregate_version, event_type)
);

CREATE INDEX outbox_events_unpublished_idx
    ON outbox_events (occurred_at, event_id)
    WHERE published_at IS NULL;