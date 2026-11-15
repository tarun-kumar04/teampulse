ALTER TABLE challenge_outbox_events
    ADD COLUMN attempt_count INTEGER NOT NULL DEFAULT 0,
    ADD COLUMN next_attempt_at TIMESTAMPTZ,
    ADD COLUMN terminal_failure_at TIMESTAMPTZ,
    ADD COLUMN last_error VARCHAR(128);

UPDATE challenge_outbox_events SET next_attempt_at = occurred_at;

ALTER TABLE challenge_outbox_events
    ALTER COLUMN next_attempt_at SET NOT NULL;

CREATE INDEX challenge_outbox_ready_idx
    ON challenge_outbox_events (next_attempt_at, occurred_at, event_id)
    WHERE published_at IS NULL AND terminal_failure_at IS NULL;