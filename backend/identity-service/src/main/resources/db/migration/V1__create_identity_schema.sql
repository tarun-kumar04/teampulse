CREATE TABLE employees (
    employee_id UUID PRIMARY KEY,
    issuer_subject VARCHAR(255) NOT NULL UNIQUE,
    active BOOLEAN NOT NULL,
    lifecycle_generation BIGINT NOT NULL CHECK (lifecycle_generation > 0),
    created_at TIMESTAMPTZ NOT NULL,
    updated_at TIMESTAMPTZ NOT NULL
);

CREATE TABLE employee_roles (
    employee_id UUID NOT NULL REFERENCES employees(employee_id) ON DELETE CASCADE,
    role_name VARCHAR(32) NOT NULL CHECK (role_name IN ('EMPLOYEE', 'MANAGER', 'ADMIN')),
    PRIMARY KEY (employee_id, role_name)
);

CREATE TABLE teams (
    team_id UUID PRIMARY KEY,
    display_name VARCHAR(120) NOT NULL,
    active BOOLEAN NOT NULL,
    created_at TIMESTAMPTZ NOT NULL,
    updated_at TIMESTAMPTZ NOT NULL
);

CREATE TABLE team_memberships (
    employee_id UUID NOT NULL REFERENCES employees(employee_id),
    team_id UUID NOT NULL REFERENCES teams(team_id),
    membership_version BIGINT NOT NULL CHECK (membership_version > 0),
    active BOOLEAN NOT NULL,
    changed_at TIMESTAMPTZ NOT NULL,
    PRIMARY KEY (employee_id, team_id)
);

CREATE INDEX team_memberships_active_team_idx ON team_memberships (team_id, employee_id) WHERE active;
CREATE INDEX team_memberships_active_employee_idx ON team_memberships (employee_id, team_id) WHERE active;

CREATE TABLE identity_outbox_events (
    event_id UUID PRIMARY KEY,
    aggregate_type VARCHAR(64) NOT NULL,
    aggregate_id VARCHAR(128) NOT NULL,
    aggregate_version BIGINT NOT NULL,
    event_type VARCHAR(128) NOT NULL,
    event_version INTEGER NOT NULL,
    correlation_id UUID NOT NULL,
    occurred_at TIMESTAMPTZ NOT NULL,
    payload JSONB NOT NULL,
    published_at TIMESTAMPTZ NULL,
    attempt_count INTEGER NOT NULL DEFAULT 0 CHECK (attempt_count >= 0),
    next_attempt_at TIMESTAMPTZ NOT NULL,
    terminal_failure_at TIMESTAMPTZ NULL,
    last_error VARCHAR(512) NULL,
    CONSTRAINT identity_outbox_aggregate_event_uq
        UNIQUE (aggregate_type, aggregate_id, aggregate_version, event_type)
);

CREATE INDEX identity_outbox_ready_idx
    ON identity_outbox_events (next_attempt_at, occurred_at, aggregate_type, aggregate_id, aggregate_version)
    WHERE published_at IS NULL AND terminal_failure_at IS NULL;
