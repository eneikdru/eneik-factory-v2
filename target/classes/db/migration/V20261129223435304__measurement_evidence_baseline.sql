-- Measurement evidence baseline: pool dispatch attempts, shadow A/B arm outcomes,
-- and configuration windows used to scope calibration queries.
-- BARCAN-TAG-08 (Data Engineer / DBA)

-- Stable identity for a unit of dispatched work. Attempts (possibly on different
-- workers after a requeue) all reference the same task_identity row.
CREATE TABLE task_identity (
    id              UUID            PRIMARY KEY,
    task_input_ref  VARCHAR(512)    NOT NULL,
    created_at      TIMESTAMPTZ     NOT NULL DEFAULT now()
);

-- One row per worker attempt at a task. A requeue after worker failure creates a
-- second row with the same task_identity_id, linking both attempts (AC3).
CREATE TABLE dispatch_attempt (
    id                  UUID            PRIMARY KEY,
    task_identity_id    UUID            NOT NULL REFERENCES task_identity (id) ON DELETE CASCADE,
    worker_id           VARCHAR(255)    NOT NULL,
    outcome             VARCHAR(32)     NOT NULL,
    duration_ms         BIGINT          NOT NULL CHECK (duration_ms >= 0),
    config_version      VARCHAR(128)    NOT NULL,
    started_at          TIMESTAMPTZ     NOT NULL,
    finished_at         TIMESTAMPTZ     NOT NULL,
    CONSTRAINT dispatch_attempt_outcome_chk
        CHECK (outcome IN ('completed', 'failed', 'cancelled', 'timed_out')),
    CONSTRAINT dispatch_attempt_time_order_chk
        CHECK (finished_at >= started_at)
);

CREATE INDEX dispatch_attempt_task_identity_idx
    ON dispatch_attempt (task_identity_id);
CREATE INDEX dispatch_attempt_config_version_idx
    ON dispatch_attempt (config_version);

-- Shadow A/B arm outcomes. Both arms of one run share correlation_id and the
-- identical task_input_ref; the UNIQUE constraint prevents duplicate arms (AC2).
CREATE TABLE ab_arm_outcome (
    id                  UUID            PRIMARY KEY,
    correlation_id      UUID            NOT NULL,
    arm                 VARCHAR(16)     NOT NULL,
    task_input_ref      VARCHAR(512)    NOT NULL,
    worker_id           VARCHAR(255)    NOT NULL,
    outcome             VARCHAR(32)     NOT NULL,
    duration_ms         BIGINT          NOT NULL CHECK (duration_ms >= 0),
    config_version      VARCHAR(128)    NOT NULL,
    recorded_at         TIMESTAMPTZ     NOT NULL DEFAULT now(),
    CONSTRAINT ab_arm_outcome_arm_chk
        CHECK (arm IN ('control', 'treatment')),
    CONSTRAINT ab_arm_outcome_outcome_chk
        CHECK (outcome IN ('completed', 'failed', 'cancelled', 'timed_out')),
    CONSTRAINT ab_arm_outcome_unique_arm
        UNIQUE (correlation_id, arm)
);

CREATE INDEX ab_arm_outcome_correlation_idx
    ON ab_arm_outcome (correlation_id);
CREATE INDEX ab_arm_outcome_config_version_idx
    ON ab_arm_outcome (config_version);

-- Configuration windows. A window is "complete" once closed_at is set; calibration
-- queries must only read evidence whose config_version belongs to a closed window (AC4).
CREATE TABLE config_window (
    config_version  VARCHAR(128)    PRIMARY KEY,
    opened_at       TIMESTAMPTZ     NOT NULL,
    closed_at       TIMESTAMPTZ     NULL,
    CONSTRAINT config_window_time_order_chk
        CHECK (closed_at IS NULL OR closed_at >= opened_at)
);

CREATE INDEX config_window_closed_idx
    ON config_window (closed_at);
