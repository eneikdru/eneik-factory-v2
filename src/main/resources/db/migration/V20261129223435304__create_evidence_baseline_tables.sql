-- Measurement evidence baseline: pool dispatch attempts and Shadow A/B arm outcomes.
-- Every record carries the configuration version in force so that scoring and
-- calibration operate on evidence rather than impressions.

CREATE TABLE dispatch_attempt (
    attempt_id            BIGSERIAL    PRIMARY KEY,
    task_identity         VARCHAR(128) NOT NULL,
    correlation_id        VARCHAR(128) NOT NULL,
    worker_id             VARCHAR(128) NOT NULL,
    configuration_version VARCHAR(64)  NOT NULL,
    attempt_number        INTEGER      NOT NULL CHECK (attempt_number >= 1),
    outcome               VARCHAR(32)  NOT NULL CHECK (outcome IN ('COMPLETED', 'FAILED', 'REQUEUED')),
    duration_millis       BIGINT       NOT NULL CHECK (duration_millis >= 0),
    started_at            TIMESTAMPTZ  NOT NULL,
    finished_at           TIMESTAMPTZ  NOT NULL,
    CONSTRAINT dispatch_attempt_window_ck CHECK (finished_at >= started_at),
    CONSTRAINT dispatch_attempt_identity_uk UNIQUE (task_identity, attempt_number)
);

CREATE INDEX dispatch_attempt_task_identity_idx ON dispatch_attempt (task_identity);
CREATE INDEX dispatch_attempt_correlation_idx   ON dispatch_attempt (correlation_id);
CREATE INDEX dispatch_attempt_config_idx        ON dispatch_attempt (configuration_version);

CREATE TABLE ab_arm_outcome (
    arm_outcome_id        BIGSERIAL    PRIMARY KEY,
    correlation_id        VARCHAR(128) NOT NULL,
    task_input_reference  VARCHAR(256) NOT NULL,
    arm                   VARCHAR(16)  NOT NULL CHECK (arm IN ('CONTROL', 'TREATMENT')),
    worker_id             VARCHAR(128) NOT NULL,
    configuration_version VARCHAR(64)  NOT NULL,
    outcome               VARCHAR(32)  NOT NULL CHECK (outcome IN ('COMPLETED', 'FAILED')),
    duration_millis       BIGINT       NOT NULL CHECK (duration_millis >= 0),
    recorded_at           TIMESTAMPTZ  NOT NULL,
    CONSTRAINT ab_arm_outcome_arm_uk UNIQUE (correlation_id, arm)
);

CREATE INDEX ab_arm_outcome_correlation_idx ON ab_arm_outcome (correlation_id);
CREATE INDEX ab_arm_outcome_config_idx      ON ab_arm_outcome (configuration_version);

-- A configuration window is complete only when every arm of every correlation id
-- recorded under that configuration version has a terminal outcome. Calibration
-- queries read exclusively from this view so partial windows never leak in.
CREATE VIEW complete_configuration_window AS
SELECT
    d.attempt_id,
    d.task_identity,
    d.correlation_id,
    d.worker_id,
    d.configuration_version,
    d.attempt_number,
    d.outcome,
    d.duration_millis,
    d.started_at,
    d.finished_at
FROM dispatch_attempt d
WHERE NOT EXISTS (
    SELECT 1
    FROM ab_arm_outcome a
    WHERE a.configuration_version = d.configuration_version
      AND a.outcome IS NULL
)
AND NOT EXISTS (
    SELECT 1
    FROM ab_arm_outcome a
    WHERE a.correlation_id = d.correlation_id
    GROUP BY a.correlation_id
    HAVING COUNT(DISTINCT a.arm) < 2
);
