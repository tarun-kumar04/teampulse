ALTER TABLE event_tracking_outbox
    ADD COLUMN attempt_count INTEGER NOT NULL DEFAULT 0 CHECK (attempt_count >= 0),
    ADD COLUMN next_attempt_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    ADD COLUMN terminal_failure_at TIMESTAMPTZ,
    ADD COLUMN last_error VARCHAR(128);

DROP INDEX event_tracking_outbox_pending_idx;
CREATE INDEX event_tracking_outbox_pending_idx
    ON event_tracking_outbox (next_attempt_at, occurred_at, event_id)
    WHERE published_at IS NULL AND terminal_failure_at IS NULL;