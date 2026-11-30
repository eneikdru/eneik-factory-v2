-- Measurement evidence baseline: pool dispatch attempts and Shadow A/B arm outcomes.
-- Reserved Flyway version supplied by the orchestrator; do not renumber.
-- Idempotent by construction (IF NOT EXISTS) so a re-run on a partially applied
-- schema cannot fail or duplicate objects.

CREATE TABLE IF NOT EXISTS dispatch_attempt (
    attempt_id            BIGSERIAL    PRIMARY KEY,
    task_identity         VARCHAR(128) NOT NULL,
    attempt_ordinal       INTEGER      NOT NULL,
    worker_id             VARCHAR(128) NOT NULL,
    duration_millis       BIGINT       NOT NULL,
    outcome               VARCHAR(32)  NOT NULL,
    configuration_version VARCHAR(128) NOT NULL,
    correlation_id        VARCHAR(128),
    task_input_ref        VARCHAR(256),
    recorded_at           TIMESTAMPTZ  NOT NULL DEFAULT now(),
    CONSTRAINT dispatch_attempt_outcome_chk
        CHECK (outcome IN ('SUCCEEDED', 'FAILED', 'CANCELLED', 'TIMED_OUT')),
    CONSTRAINT dispatch_attempt_duration_chk
        CHECK (duration_millis >= 0),
    CONSTRAINT dispatch_attempt_ordinal_chk
        CHECK (attempt_ordinal >= 1),
    CONSTRAINT dispatch_attempt_identity_ordinal_uq
        UNIQUE (task_identity, attempt_ordinal)
);

CREATE INDEX IF NOT EXISTS dispatch_attempt_task_identity_idx
    ON dispatch_attempt (task_identity);

CREATE INDEX IF NOT EXISTS dispatch_attempt_configuration_version_idx
    ON dispatch_attempt (configuration_version);

CREATE INDEX IF NOT EXISTS dispatch_attempt_correlation_id_idx
    ON dispatch_attempt (correlation_id);

CREATE TABLE IF NOT EXISTS ab_arm_outcome (
    arm_outcome_id        BIGSERIAL    PRIMARY KEY,
    correlation_id        VARCHAR(128) NOT NULL,
    arm                   VARCHAR(16)  NOT NULL,
    task_input_ref        VARCHAR(256) NOT NULL,
    worker_id             VARCHAR(128) NOT NULL,
    duration_millis       BIGINT       NOT NULL,
    outcome               VARCHAR(32)  NOT NULL,
    configuration_version VARCHAR(128) NOT NULL,
    recorded_at           TIMESTAMPTZ  NOT NULL DEFAULT now(),
    CONSTRAINT ab_arm_outcome_arm_chk
        CHECK (arm IN ('CONTROL', 'TREATMENT')),
    CONSTRAINT ab_arm_outcome_outcome_chk
        CHECK (outcome IN ('SUCCEEDED', 'FAILED', 'CANCELLED', 'TIMED_OUT')),
    CONSTRAINT ab_arm_outcome_duration_chk
        CHECK (duration_millis >= 0),
    CONSTRAINT ab_arm_outcome_correlation_arm_uq
        UNIQUE (correlation_id, arm)
);

CREATE INDEX IF NOT EXISTS ab_arm_outcome_correlation_id_idx
    ON ab_arm_outcome (correlation_id);

CREATE INDEX IF NOT EXISTS ab_arm_outcome_configuration_version_idx
    ON ab_arm_outcome (configuration_version);

-- Calibration reads must only see records from a complete configuration window.
-- A window is complete when every attempt recorded under a configuration_version
-- carries a non-null correlation_id and task_input_ref, i.e. the evidence is
-- attributable. This view is the single read path used by calibration queries.
CREATE OR REPLACE VIEW calibration_evidence_window AS
SELECT
    d.attempt_id,
    d.task_identity,
    d.attempt_ordinal,
    d.worker_id,
    d.duration_millis,
    d.outcome,
    d.configuration_version,
    d.correlation_id,
    d.task_input_ref,
    d.recorded_at
FROM dispatch_attempt d
WHERE d.correlation_id IS NOT NULL
  AND d.task_input_ref IS NOT NULL
  AND NOT EXISTS (
      SELECT 1
      FROM dispatch_attempt incomplete
      WHERE incomplete.configuration_version = d.configuration_version
        AND (incomplete.correlation_id IS NULL OR incomplete.task_input_ref IS NULL)
  );
