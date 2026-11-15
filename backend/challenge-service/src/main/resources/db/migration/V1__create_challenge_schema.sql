CREATE TABLE challenges (
    challenge_id UUID PRIMARY KEY,
    team_id UUID NOT NULL,
    creator_employee_id UUID NOT NULL,
    name VARCHAR(120) NOT NULL,
    start_at TIMESTAMPTZ NOT NULL,
    end_at TIMESTAMPTZ NOT NULL,
    points_per_activity INTEGER NOT NULL CHECK (points_per_activity > 0),
    aggregate_version BIGINT NOT NULL DEFAULT 1,
    created_at TIMESTAMPTZ NOT NULL,
    CONSTRAINT challenges_time_window CHECK (end_at > start_at)
);
CREATE INDEX challenges_team_start_idx ON challenges (team_id, start_at, challenge_id);

CREATE TABLE challenge_activity_types (
    challenge_id UUID NOT NULL REFERENCES challenges(challenge_id) ON DELETE CASCADE,
    activity_type VARCHAR(64) NOT NULL,
    CONSTRAINT challenge_activity_types_pk PRIMARY KEY (challenge_id, activity_type)
);

CREATE TABLE challenge_badge_rules (
    badge_rule_id UUID PRIMARY KEY,
    challenge_id UUID NOT NULL REFERENCES challenges(challenge_id) ON DELETE CASCADE,
    badge_code VARCHAR(64) NOT NULL,
    minimum_progress BIGINT NOT NULL CHECK (minimum_progress > 0),
    CONSTRAINT challenge_badge_rules_code_uq UNIQUE (challenge_id, badge_code),
    CONSTRAINT challenge_badge_rules_threshold_uq UNIQUE (challenge_id, minimum_progress)
);

CREATE TABLE challenge_participations (
    participation_id UUID PRIMARY KEY,
    challenge_id UUID NOT NULL REFERENCES challenges(challenge_id) ON DELETE CASCADE,
    employee_id UUID NOT NULL,
    status VARCHAR(16) NOT NULL CHECK (status IN ('ACTIVE', 'LEFT')),
    leaderboard_opt_in BOOLEAN NOT NULL DEFAULT FALSE,
    progress_value BIGINT NOT NULL DEFAULT 0 CHECK (progress_value >= 0),
    progress_version BIGINT NOT NULL DEFAULT 0,
    joined_at TIMESTAMPTZ NOT NULL,
    left_at TIMESTAMPTZ NULL,
    CONSTRAINT challenge_participations_employee_uq UNIQUE (challenge_id, employee_id),
    CONSTRAINT challenge_participations_status_ck CHECK ((status = 'ACTIVE' AND left_at IS NULL) OR status = 'LEFT')
);
CREATE INDEX challenge_participations_team_progress_idx ON challenge_participations (challenge_id, status, progress_value DESC);
CREATE INDEX challenge_participations_employee_idx ON challenge_participations (employee_id, joined_at DESC);

CREATE TABLE challenge_badge_awards (
    badge_award_id UUID PRIMARY KEY,
    challenge_id UUID NOT NULL REFERENCES challenges(challenge_id) ON DELETE CASCADE,
    participation_id UUID NOT NULL REFERENCES challenge_participations(participation_id) ON DELETE CASCADE,
    employee_id UUID NOT NULL,
    badge_code VARCHAR(64) NOT NULL,
    awarded_at TIMESTAMPTZ NOT NULL,
    CONSTRAINT challenge_badge_awards_once_uq UNIQUE (participation_id, badge_code)
);
CREATE INDEX challenge_badge_awards_employee_idx ON challenge_badge_awards (employee_id, awarded_at DESC);

CREATE TABLE processed_activity_events (
    event_id UUID PRIMARY KEY,
    completion_id UUID NOT NULL UNIQUE,
    processed_at TIMESTAMPTZ NOT NULL
);

CREATE TABLE challenge_outbox_events (
    event_id UUID PRIMARY KEY,
    aggregate_type VARCHAR(64) NOT NULL,
    aggregate_key VARCHAR(128) NOT NULL,
    aggregate_version BIGINT NOT NULL,
    event_type VARCHAR(128) NOT NULL,
    event_version INTEGER NOT NULL,
    correlation_id UUID NOT NULL,
    occurred_at TIMESTAMPTZ NOT NULL,
    payload JSONB NOT NULL,
    published_at TIMESTAMPTZ NULL,
    CONSTRAINT challenge_outbox_aggregate_event_uq
        UNIQUE (aggregate_type, aggregate_key, aggregate_version, event_type)
);
CREATE INDEX challenge_outbox_unpublished_idx ON challenge_outbox_events (occurred_at, event_id)
    WHERE published_at IS NULL;

CREATE TABLE challenge_idempotency (
    employee_id UUID NOT NULL,
    operation VARCHAR(32) NOT NULL,
    idempotency_key VARCHAR(128) NOT NULL,
    request_fingerprint VARCHAR(64) NOT NULL,
    response_json TEXT NOT NULL,
    created_at TIMESTAMPTZ NOT NULL,
    expires_at TIMESTAMPTZ NOT NULL,
    CONSTRAINT challenge_idempotency_pk PRIMARY KEY (employee_id, operation, idempotency_key)
);
CREATE INDEX challenge_idempotency_expires_idx ON challenge_idempotency (expires_at);
