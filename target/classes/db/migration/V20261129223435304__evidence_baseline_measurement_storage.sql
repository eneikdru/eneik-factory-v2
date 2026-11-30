-- Evidence baseline measurement storage (BARCAN-TAG-08)
-- Stores pool dispatch attempts and Shadow A/B outcomes together with the
-- configuration version in force, so scoring and calibration operate on
-- recorded evidence rather than impressions.

-- A configuration window is a contiguous period during which one exact
-- configuration version was in force. Calibration may only read records
-- belonging to a window that has been closed (complete).
CREATE TABLE configuration_window (
    configuration_version VARCHAR(64) PRIMARY KEY,
    opened_at             TIMESTAMPTZ NOT NULL,
    closed_at             TIMESTAMPTZ,
    is_complete           BOOLEAN     NOT NULL DEFAULT FALSE,
    CONSTRAINT configuration_window_closed_after_open
        CHECK (closed_at IS NULL OR closed_at >= opened_at),
    CONSTRAINT configuration_window_complete_requires_close
        CHECK (NOT is_complete OR closed_at IS NOT NULL)
);

-- One logical unit of work. Requeues after worker failure create additional
-- attempts, never additional task identities.
CREATE TABLE dispatch_task (
    task_id         UUID        PRIMARY KEY,
    task_input_ref  VARCHAR(255) NOT NULL,
    created_at      TIMESTAMPTZ NOT NULL DEFAULT now()
);

-- One attempt at executing a dispatch task on a specific worker.
-- outcome is one of COMPLETED / FAILED; duration is recorded in milliseconds.
CREATE TABLE dispatch_attempt (
    attempt_id            UUID        PRIMARY KEY,
    task_id               UUID        NOT NULL REFERENCES dispatch_task (task_id),
    worker_id             VARCHAR(128) NOT NULL,
    attempt_number        INTEGER     NOT NULL,
    duration_ms           BIGINT      NOT NULL,
    outcome               VARCHAR(16) NOT NULL,
    configuration_version VARCHAR(64) NOT NULL REFERENCES configuration_window (configuration_version),
    recorded_at           TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT dispatch_attempt_outcome_valid
        CHECK (outcome IN ('COMPLETED', 'FAILED')),
    CONSTRAINT dispatch_attempt_duration_non_negative
        CHECK (duration_ms >= 0),
    CONSTRAINT dispatch_attempt_number_positive
        CHECK (attempt_number > 0),
    CONSTRAINT dispatch_attempt_unique_per_task
        UNIQUE (task_id, attempt_number)
);

CREATE INDEX dispatch_attempt_task_idx
    ON dispatch_attempt (task_id);
CREATE INDEX dispatch_attempt_configuration_idx
    ON dispatch_attempt (configuration_version);

-- A Shadow A/B run compares two arms over the identical task input.
-- Both arms share one correlation id and one task input reference.
CREATE TABLE shadow_ab_run (
    correlation_id  UUID        PRIMARY KEY,
    task_input_ref  VARCHAR(255) NOT NULL,
    configuration_version VARCHAR(64) NOT NULL REFERENCES configuration_window (configuration_version),
    started_at      TIMESTAMPTZ NOT NULL DEFAULT now()
);

-- One arm outcome of a Shadow A/B run. The unique constraint makes a repeated
-- write of the same arm idempotent instead of duplicating evidence.
CREATE TABLE shadow_ab_arm_outcome (
    correlation_id  UUID        NOT NULL REFERENCES shadow_ab_run (correlation_id),
    arm             VARCHAR(16) NOT NULL,
    worker_id       VARCHAR(128) NOT NULL,
    duration_ms     BIGINT      NOT NULL,
    outcome         VARCHAR(16) NOT NULL,
    recorded_at     TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT shadow_ab_arm_outcome_pk
        PRIMARY KEY (correlation_id, arm),
    CONSTRAINT shadow_ab_arm_valid
        CHECK (arm IN ('CONTROL', 'TREATMENT')),
    CONSTRAINT shadow_ab_arm_outcome_valid
        CHECK (outcome IN ('COMPLETED', 'FAILED')),
    CONSTRAINT shadow_ab_arm_duration_non_negative
        CHECK (duration_ms >= 0)
);

-- Calibration reads only evidence from complete configuration windows.
CREATE VIEW calibration_evidence AS
SELECT
    a.attempt_id,
    a.task_id,
    a.worker_id,
    a.duration_ms,
    a.outcome,
    a.configuration_version,
    a.recorded_at
FROM dispatch_attempt a
JOIN configuration_window w
    ON w.configuration_version = a.configuration_version
WHERE w.is_complete = TRUE;
