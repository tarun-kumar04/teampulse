CREATE TABLE identity_event_offsets (
    aggregate_type VARCHAR(64) NOT NULL,
    aggregate_key VARCHAR(128) NOT NULL,
    aggregate_version BIGINT NOT NULL CHECK (aggregate_version > 0),
    last_event_id UUID NOT NULL,
    CONSTRAINT identity_event_offsets_pk PRIMARY KEY (aggregate_type, aggregate_key)
);