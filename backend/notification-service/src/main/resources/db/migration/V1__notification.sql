CREATE TABLE notification_preference (
 employee_id uuid PRIMARY KEY,
 local_opt_in boolean NOT NULL DEFAULT false,
 quiet_start time, quiet_end time, quiet_zone varchar(100),
 CHECK ((quiet_start IS NULL AND quiet_end IS NULL AND quiet_zone IS NULL) OR
        (quiet_start IS NOT NULL AND quiet_end IS NOT NULL AND quiet_zone IS NOT NULL AND quiet_start <> quiet_end))
);
CREATE TABLE processed_event (
 event_id uuid PRIMARY KEY, payload_hash char(64) NOT NULL, processed_at timestamptz NOT NULL DEFAULT now()
);
CREATE TABLE aggregate_cursor (
 source varchar(100) NOT NULL, event_type varchar(100) NOT NULL, aggregate_id varchar(300) NOT NULL,
 version bigint NOT NULL, event_id uuid NOT NULL,
 PRIMARY KEY (source, event_type, aggregate_id)
);
CREATE TABLE notification_request (
 request_id uuid PRIMARY KEY, request_hash char(64) NOT NULL
);
CREATE TABLE notification (
 id uuid PRIMARY KEY, request_id uuid NOT NULL UNIQUE, request_hash char(64) NOT NULL,
 employee_id uuid NOT NULL, template_key varchar(64) NOT NULL,
 status varchar(20) NOT NULL CHECK (status IN ('PENDING','IN_FLIGHT','SENT','CANCELLED')),
 created_at timestamptz NOT NULL DEFAULT now(), read_at timestamptz,
 lease_id uuid, lease_until timestamptz, next_attempt_at timestamptz NOT NULL DEFAULT now(),
 attempts integer NOT NULL DEFAULT 0
);
CREATE INDEX notification_owner_history ON notification(employee_id, created_at DESC, id DESC);
CREATE INDEX notification_delivery_queue ON notification(status, next_attempt_at, lease_until);