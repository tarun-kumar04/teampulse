ALTER TABLE outbox_events
    ADD COLUMN attempt_count INTEGER NOT NULL DEFAULT 0 CHECK (attempt_count >= 0),
    ADD COLUMN next_attempt_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    ADD COLUMN terminal_failure_at TIMESTAMPTZ NULL,
    ADD COLUMN last_error VARCHAR(512) NULL;

UPDATE outbox_events
SET next_attempt_at = occurred_at
WHERE published_at IS NULL;

CREATE INDEX outbox_events_ready_idx
    ON outbox_events (next_attempt_at, occurred_at, aggregate_type, aggregate_id, aggregate_version)
    WHERE published_at IS NULL AND terminal_failure_at IS NULL;

CREATE INDEX outbox_events_terminal_retention_idx
    ON outbox_events (occurred_at)
    WHERE terminal_failure_at IS NOT NULL AND published_at IS NULL;