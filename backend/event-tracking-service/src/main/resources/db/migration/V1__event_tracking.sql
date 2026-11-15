-- Employee rows serialize first and subsequent completions, including idempotent retries.
CREATE TABLE event_tracking_employees (
    employee_id UUID PRIMARY KEY,
    streak_id UUID NOT NULL UNIQUE,
    streak_version BIGINT NOT NULL DEFAULT 0 CHECK (streak_version >= 0)
);

CREATE TABLE activity_completions (
    completion_id UUID PRIMARY KEY,
    employee_id UUID NOT NULL REFERENCES event_tracking_employees(employee_id),
    idempotency_key VARCHAR(128) NOT NULL,
    activity_type VARCHAR(64) NOT NULL CHECK (activity_type IN ('WALKING', 'RUNNING', 'CYCLING', 'SWIMMING', 'YOGA', 'MEDITATION', 'WORKOUT', 'OTHER')),
    completion_time TIMESTAMPTZ NOT NULL,
    completion_nanos INTEGER NOT NULL CHECK (completion_nanos BETWEEN 0 AND 999999999),
    time_zone VARCHAR(128) NOT NULL,
    completion_day DATE NOT NULL,
    habit_id UUID,
    challenge_id UUID,
    team_id UUID,
    sharing_scope VARCHAR(16) NOT NULL CHECK (sharing_scope IN ('PRIVATE', 'CHALLENGE')),
    event_id UUID NOT NULL UNIQUE,
    correlation_id UUID NOT NULL,
    created_at TIMESTAMPTZ NOT NULL,
    CONSTRAINT activity_completion_idempotency_uq UNIQUE (employee_id, idempotency_key),
    CONSTRAINT activity_completion_sharing_ck CHECK (
        (sharing_scope = 'PRIVATE' AND challenge_id IS NULL AND team_id IS NULL)
        OR (sharing_scope = 'CHALLENGE' AND challenge_id IS NOT NULL)
    )
);
CREATE INDEX activity_history_idx ON activity_completions (employee_id, completion_time DESC, completion_nanos DESC, completion_id DESC);
CREATE INDEX activity_days_idx ON activity_completions (employee_id, completion_day, completion_time DESC, completion_nanos DESC, completion_id DESC);

-- A deletion is terminal, even when lifecycle events arrive out of order.
CREATE TABLE habit_owner_references (
    habit_id UUID PRIMARY KEY,
    owner_employee_id UUID,
    aggregate_version BIGINT NOT NULL CHECK (aggregate_version > 0),
    deleted BOOLEAN NOT NULL,
    CHECK (deleted OR owner_employee_id IS NOT NULL)
);

CREATE TABLE event_tracking_outbox (
    event_id UUID PRIMARY KEY,
    source VARCHAR(128) NOT NULL,
    detail_type VARCHAR(128) NOT NULL,
    aggregate_id UUID NOT NULL,
    aggregate_version BIGINT NOT NULL CHECK (aggregate_version > 0),
    correlation_id UUID NOT NULL,
    occurred_at TIMESTAMPTZ NOT NULL,
    detail JSONB NOT NULL,
    published_at TIMESTAMPTZ,
    CONSTRAINT event_tracking_outbox_aggregate_uq UNIQUE (detail_type, aggregate_id, aggregate_version)
);
CREATE INDEX event_tracking_outbox_pending_idx ON event_tracking_outbox (occurred_at, event_id) WHERE published_at IS NULL;