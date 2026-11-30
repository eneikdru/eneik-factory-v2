-- Measurement evidence schema: pool dispatch attempts and Shadow A/B arm outcomes.
-- Every record carries the configuration version in force so that scoring and
-- calibration operate on evidence rather than impressions.

CREATE TABLE IF NOT EXISTS dispatch_attempt (
    id                    BIGSERIAL    PRIMARY KEY,
    task_identity         VARCHAR(128) NOT NULL,
    attempt_number        INTEGER      NOT NULL CHECK (attempt_number >= 1),
    worker_id             VARCHAR(128) NOT NULL,
    duration_millis       BIGINT       NOT NULL CHECK (duration_millis >= 0),
    outcome               VARCHAR(32)  NOT NULL CHECK (outcome IN ('COMPLETED', 'FAILED', 'REQUEUED')),
    configuration_version VARCHAR(64)  NOT NULL,
    correlation_id        VARCHAR(128),
    task_input_reference  VARCHAR(256) NOT NULL,
    recorded_at           TIMESTAMPTZ  NOT NULL DEFAULT now(),
    CONSTRAINT uq_dispatch_attempt_task_attempt UNIQUE (task_identity, attempt_number)
);

CREATE INDEX IF NOT EXISTS idx_dispatch_attempt_task_identity
    ON dispatch_attempt (task_identity);

CREATE INDEX IF NOT EXISTS idx_dispatch_attempt_configuration_version
    ON dispatch_attempt (configuration_version);

CREATE INDEX IF NOT EXISTS idx_dispatch_attempt_correlation_id
    ON dispatch_attempt (correlation_id);

CREATE TABLE IF NOT EXISTS ab_arm_outcome (
    id                    BIGSERIAL    PRIMARY KEY,
    correlation_id        VARCHAR(128) NOT NULL,
    arm                   VARCHAR(16)  NOT NULL CHECK (arm IN ('CONTROL', 'TREATMENT')),
    outcome               VARCHAR(32)  NOT NULL CHECK (outcome IN ('COMPLETED', 'FAILED')),
    configuration_version VARCHAR(64)  NOT NULL,
    task_input_reference  VARCHAR(256) NOT NULL,
    duration_millis       BIGINT       NOT NULL CHECK (duration_millis >= 0),
    recorded_at           TIMESTAMPTZ  NOT NULL DEFAULT now(),
    CONSTRAINT uq_ab_arm_outcome_correlation_arm UNIQUE (correlation_id, arm)
);

CREATE INDEX IF NOT EXISTS idx_ab_arm_outcome_correlation_id
    ON ab_arm_outcome (correlation_id);

CREATE INDEX IF NOT EXISTS idx_ab_arm_outcome_configuration_version
    ON ab_arm_outcome (configuration_version);

-- A configuration window is complete when every dispatch attempt recorded under
-- that configuration_version has a terminal outcome and no attempt is still
-- pending. Calibration queries must read only from complete windows.
CREATE OR REPLACE VIEW complete_configuration_window AS
SELECT
    configuration_version,
    MIN(recorded_at) AS window_started_at,
    MAX(recorded_at) AS window_ended_at,
    COUNT(*)         AS attempt_count
FROM dispatch_attempt
GROUP BY configuration_version
HAVING COUNT(*) FILTER (WHERE outcome NOT IN ('COMPLETED', 'FAILED')) = 0;
