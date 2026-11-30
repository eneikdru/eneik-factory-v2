-- Measurement evidence schema: pool dispatch attempts and Shadow A/B outcomes.
-- Every record carries the configuration version in force at dispatch time so that
-- scoring and calibration operate on evidence rather than impressions.

CREATE TABLE IF NOT EXISTS measurement_configuration (
    configuration_version VARCHAR(64) PRIMARY KEY,
    description           TEXT,
    window_started_at     TIMESTAMPTZ NOT NULL,
    window_closed_at      TIMESTAMPTZ,
    is_complete           BOOLEAN     NOT NULL DEFAULT FALSE,
    CONSTRAINT measurement_configuration_window_order
        CHECK (window_closed_at IS NULL OR window_closed_at >= window_started_at),
    CONSTRAINT measurement_configuration_complete_requires_close
        CHECK (is_complete = FALSE OR window_closed_at IS NOT NULL)
);

CREATE TABLE IF NOT EXISTS measurement_task_identity (
    task_identity_id UUID        PRIMARY KEY,
    task_input_ref   VARCHAR(255) NOT NULL,
    created_at       TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE TABLE IF NOT EXISTS measurement_dispatch_attempt (
    attempt_id            UUID         PRIMARY KEY,
    task_identity_id      UUID         NOT NULL
        REFERENCES measurement_task_identity (task_identity_id),
    attempt_ordinal       INTEGER      NOT NULL,
    worker_id             VARCHAR(128) NOT NULL,
    duration_millis       BIGINT       NOT NULL,
    outcome               VARCHAR(32)  NOT NULL,
    configuration_version VARCHAR(64)  NOT NULL
        REFERENCES measurement_configuration (configuration_version),
    dispatched_at         TIMESTAMPTZ  NOT NULL,
    CONSTRAINT measurement_dispatch_attempt_duration_non_negative
        CHECK (duration_millis >= 0),
    CONSTRAINT measurement_dispatch_attempt_ordinal_positive
        CHECK (attempt_ordinal >= 1),
    CONSTRAINT measurement_dispatch_attempt_outcome_known
        CHECK (outcome IN ('COMPLETED', 'FAILED', 'ABANDONED')),
    CONSTRAINT measurement_dispatch_attempt_ordinal_unique
        UNIQUE (task_identity_id, attempt_ordinal)
);

CREATE INDEX IF NOT EXISTS idx_measurement_dispatch_attempt_configuration
    ON measurement_dispatch_attempt (configuration_version, dispatched_at);

CREATE INDEX IF NOT EXISTS idx_measurement_dispatch_attempt_task_identity
    ON measurement_dispatch_attempt (task_identity_id, attempt_ordinal);

CREATE TABLE IF NOT EXISTS measurement_ab_run (
    ab_run_id             UUID         PRIMARY KEY,
    correlation_id        UUID         NOT NULL,
    arm                   VARCHAR(16)  NOT NULL,
    task_input_ref        VARCHAR(255) NOT NULL,
    configuration_version VARCHAR(64)  NOT NULL
        REFERENCES measurement_configuration (configuration_version),
    started_at            TIMESTAMPTZ  NOT NULL,
    CONSTRAINT measurement_ab_run_arm_known
        CHECK (arm IN ('CONTROL', 'TREATMENT')),
    CONSTRAINT measurement_ab_run_correlation_arm_unique
        UNIQUE (correlation_id, arm)
);

CREATE INDEX IF NOT EXISTS idx_measurement_ab_run_correlation
    ON measurement_ab_run (correlation_id);

CREATE TABLE IF NOT EXISTS measurement_ab_outcome (
    ab_run_id       UUID        PRIMARY KEY
        REFERENCES measurement_ab_run (ab_run_id),
    outcome         VARCHAR(32) NOT NULL,
    duration_millis BIGINT      NOT NULL,
    recorded_at     TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT measurement_ab_outcome_duration_non_negative
        CHECK (duration_millis >= 0),
    CONSTRAINT measurement_ab_outcome_known
        CHECK (outcome IN ('COMPLETED', 'FAILED', 'ABANDONED'))
);

-- Calibration reads only complete configuration windows. The completeness flag is
-- written through a guarded conditional update so a concurrent close cannot be
-- silently overwritten by a stale read-then-save.
CREATE OR REPLACE VIEW measurement_calibration_evidence AS
SELECT
    d.attempt_id,
    d.task_identity_id,
    d.attempt_ordinal,
    d.worker_id,
    d.duration_millis,
    d.outcome,
    d.configuration_version,
    d.dispatched_at
FROM measurement_dispatch_attempt d
JOIN measurement_configuration c
    ON c.configuration_version = d.configuration_version
WHERE c.is_complete = TRUE;
