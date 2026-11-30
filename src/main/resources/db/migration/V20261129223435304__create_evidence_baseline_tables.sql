-- Measurement evidence baseline: pool dispatch attempts and A/B arm outcomes.
-- Reserved version V20261129223435304 (orchestrator-assigned, unique by construction).
-- Idempotent by construction: every object is created with IF NOT EXISTS so that
-- sibling branches that already shipped a table with the same name do not collide.

-- ---------------------------------------------------------------------------
-- Configuration windows: a versioned snapshot of the configuration in force.
-- Calibration may only read evidence from a *complete* window.
-- ---------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS configuration_window (
    configuration_version VARCHAR(64)  PRIMARY KEY,
    opened_at             TIMESTAMPTZ  NOT NULL,
    closed_at             TIMESTAMPTZ  NULL,
    is_complete           BOOLEAN      NOT NULL DEFAULT FALSE,
    CONSTRAINT configuration_window_closed_after_open
        CHECK (closed_at IS NULL OR closed_at >= opened_at),
    CONSTRAINT configuration_window_complete_requires_close
        CHECK (NOT is_complete OR closed_at IS NOT NULL)
);

-- ---------------------------------------------------------------------------
-- Task identity: one logical unit of work, stable across requeues/retries.
-- ---------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS evidence_task_identity (
    task_identity_id UUID         PRIMARY KEY,
    task_input_ref   VARCHAR(255) NOT NULL,
    created_at       TIMESTAMPTZ  NOT NULL DEFAULT now()
);

-- ---------------------------------------------------------------------------
-- Dispatch attempts: one row per worker execution of a task identity.
-- Stores worker id, duration, outcome and the configuration version in force.
-- ---------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS dispatch_attempt (
    attempt_id             UUID          PRIMARY KEY,
    task_identity_id       UUID          NOT NULL
        REFERENCES evidence_task_identity (task_identity_id),
    attempt_ordinal        INTEGER       NOT NULL,
    worker_id              VARCHAR(128)  NOT NULL,
    started_at             TIMESTAMPTZ   NOT NULL,
    finished_at            TIMESTAMPTZ   NULL,
    duration_ms            BIGINT        NULL,
    outcome                VARCHAR(32)   NOT NULL,
    configuration_version  VARCHAR(64)   NOT NULL
        REFERENCES configuration_window (configuration_version),
    CONSTRAINT dispatch_attempt_outcome_valid
        CHECK (outcome IN ('SUCCEEDED', 'FAILED', 'CANCELLED', 'TIMED_OUT')),
    CONSTRAINT dispatch_attempt_duration_non_negative
        CHECK (duration_ms IS NULL OR duration_ms >= 0),
    CONSTRAINT dispatch_attempt_ordinal_positive
        CHECK (attempt_ordinal >= 1),
    CONSTRAINT dispatch_attempt_unique_ordinal
        UNIQUE (task_identity_id, attempt_ordinal)
);

CREATE INDEX IF NOT EXISTS idx_dispatch_attempt_task_identity
    ON dispatch_attempt (task_identity_id);
CREATE INDEX IF NOT EXISTS idx_dispatch_attempt_configuration
    ON dispatch_attempt (configuration_version);

-- ---------------------------------------------------------------------------
-- A/B arm outcomes: both arms of one shadow run share a correlation id and
-- the identical task input reference.
-- ---------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS ab_arm_outcome (
    ab_outcome_id          UUID          PRIMARY KEY,
    correlation_id         UUID          NOT NULL,
    arm                    VARCHAR(16)   NOT NULL,
    task_identity_id       UUID          NOT NULL
        REFERENCES evidence_task_identity (task_identity_id),
    task_input_ref         VARCHAR(255)  NOT NULL,
    attempt_id             UUID          NULL
        REFERENCES dispatch_attempt (attempt_id),
    outcome                VARCHAR(32)   NOT NULL,
    configuration_version  VARCHAR(64)   NOT NULL
        REFERENCES configuration_window (configuration_version),
    recorded_at            TIMESTAMPTZ   NOT NULL DEFAULT now(),
    CONSTRAINT ab_arm_outcome_arm_valid
        CHECK (arm IN ('A', 'B')),
    CONSTRAINT ab_arm_outcome_outcome_valid
        CHECK (outcome IN ('SUCCEEDED', 'FAILED', 'CANCELLED', 'TIMED_OUT')),
    CONSTRAINT ab_arm_outcome_unique_arm_per_correlation
        UNIQUE (correlation_id, arm)
);

CREATE INDEX IF NOT EXISTS idx_ab_arm_outcome_correlation
    ON ab_arm_outcome (correlation_id);
CREATE INDEX IF NOT EXISTS idx_ab_arm_outcome_configuration
    ON ab_arm_outcome (configuration_version);

-- ---------------------------------------------------------------------------
-- Calibration read model: only evidence from complete configuration windows.
-- ---------------------------------------------------------------------------
CREATE OR REPLACE VIEW calibration_evidence AS
SELECT
    d.attempt_id,
    d.task_identity_id,
    d.worker_id,
    d.duration_ms,
    d.outcome,
    d.configuration_version
FROM dispatch_attempt d
JOIN configuration_window c
    ON c.configuration_version = d.configuration_version
WHERE c.is_complete = TRUE;
