-- Measurement evidence baseline: pool dispatch telemetry and Shadow A/B outcomes.
-- Every row is one completed or failed dispatch attempt, stamped with the
-- configuration version that was in force when the attempt ran.

CREATE TABLE measurement_configuration_window (
    configuration_version VARCHAR(64) PRIMARY KEY,
    opened_at             TIMESTAMPTZ NOT NULL,
    closed_at             TIMESTAMPTZ,
    CONSTRAINT measurement_configuration_window_closed_after_open
        CHECK (closed_at IS NULL OR closed_at > opened_at)
);

CREATE TABLE measurement_dispatch_attempt (
    id                    BIGSERIAL PRIMARY KEY,
    -- One task identity survives requeues: every attempt of the same logical
    -- task carries the same task_identity, so a retry on another worker is
    -- linked to the original attempt rather than orphaned.
    task_identity         UUID        NOT NULL,
    attempt_number        INTEGER     NOT NULL,
    worker_id             VARCHAR(128) NOT NULL,
    duration_millis       BIGINT      NOT NULL,
    outcome               VARCHAR(16) NOT NULL,
    configuration_version VARCHAR(64) NOT NULL,
    -- Shadow A/B: both arms of one run share this correlation id and point at
    -- the identical task input reference.
    correlation_id        UUID,
    ab_arm                VARCHAR(16),
    task_input_ref        VARCHAR(512),
    recorded_at           TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT measurement_dispatch_attempt_outcome_valid
        CHECK (outcome IN ('COMPLETED', 'FAILED')),
    CONSTRAINT measurement_dispatch_attempt_duration_non_negative
        CHECK (duration_millis >= 0),
    CONSTRAINT measurement_dispatch_attempt_attempt_number_positive
        CHECK (attempt_number >= 1),
    CONSTRAINT measurement_dispatch_attempt_ab_arm_valid
        CHECK (ab_arm IS NULL OR ab_arm IN ('A', 'B')),
    -- An A/B arm is meaningless without the correlation id that pairs it.
    CONSTRAINT measurement_dispatch_attempt_ab_pairing
        CHECK ((ab_arm IS NULL) = (correlation_id IS NULL)),
    CONSTRAINT measurement_dispatch_attempt_configuration_fk
        FOREIGN KEY (configuration_version)
            REFERENCES measurement_configuration_window (configuration_version),
    CONSTRAINT measurement_dispatch_attempt_identity_unique
        UNIQUE (task_identity, attempt_number)
);

-- Requeue linkage: find every attempt of one task identity in order.
CREATE INDEX measurement_dispatch_attempt_task_identity_idx
    ON measurement_dispatch_attempt (task_identity, attempt_number);

-- Shadow A/B pairing: both arms of a run under one correlation id.
CREATE INDEX measurement_dispatch_attempt_correlation_idx
    ON measurement_dispatch_attempt (correlation_id)
    WHERE correlation_id IS NOT NULL;

-- Calibration reads only evidence from complete configuration windows.
CREATE INDEX measurement_dispatch_attempt_calibration_idx
    ON measurement_dispatch_attempt (configuration_version, recorded_at)
    WHERE configuration_version IS NOT NULL;
