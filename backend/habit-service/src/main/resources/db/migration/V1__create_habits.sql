CREATE TABLE habits (
    habit_id UUID PRIMARY KEY,
    owner_employee_id UUID NOT NULL,
    title VARCHAR(120) NOT NULL,
    activity_type VARCHAR(64) NOT NULL,
    cadence VARCHAR(32) NOT NULL,
    visibility VARCHAR(16) NOT NULL DEFAULT 'PRIVATE',
    created_at TIMESTAMPTZ NOT NULL,
    updated_at TIMESTAMPTZ NOT NULL,
    CONSTRAINT habits_private_visibility CHECK (visibility = 'PRIVATE')
);

CREATE INDEX habits_owner_created_id_idx
    ON habits (owner_employee_id, created_at DESC, habit_id ASC);

CREATE TABLE habit_create_idempotency (
    owner_employee_id UUID NOT NULL,
    idempotency_key VARCHAR(128) NOT NULL,
    habit_id UUID NOT NULL,
    request_fingerprint VARCHAR(64) NOT NULL,
    response_json TEXT NOT NULL,
    location VARCHAR(200) NOT NULL,
    created_at TIMESTAMPTZ NOT NULL,
    expires_at TIMESTAMPTZ NOT NULL,
    CONSTRAINT habit_create_idempotency_pk PRIMARY KEY (owner_employee_id, idempotency_key)
);

CREATE INDEX habit_create_idempotency_expires_idx
    ON habit_create_idempotency (expires_at);
