-- Evidence baseline schema for pool dispatch and Shadow A/B measurement.
-- Canonical migration at the orchestrator-reserved version V20261129223435304.
-- Stores every pool dispatch and A/B outcome together with the configuration
-- version in force, so scoring and calibration operate on evidence.

CREATE TABLE IF NOT EXISTS configuration_window (
    configuration_version VARCHAR(64) PRIMARY KEY,
    activated_at          TIMESTAMPTZ NOT NULL,
    retired_at            TIMESTAMPTZ,
    CONSTRAINT configuration_window_ordered
        CHECK (retired_at IS NULL OR retired_at > activated_at)
);

CREATE TABLE IF NOT EXISTS task_identity (
    task_id      VARCHAR(64) PRIMARY KEY,
    created_at   TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE TABLE IF NOT EXISTS dispatch_attempt (
    attempt_id            BIGSERIAL PRIMARY KEY,
    task_id               VARCHAR(64) NOT NULL REFERENCES task_identity (task_id),
    attempt_number        INTEGER NOT NULL,
    worker_id             VARCHAR(128) NOT NULL,
    duration_millis       BIGINT NOT NULL,
    outcome               VARCHAR(32) NOT NULL,
    configuration_version VARCHAR(64) NOT NULL REFERENCES configuration_window (configuration_version),
    started_at            TIMESTAMPTZ NOT NULL,
    finished_at           TIMESTAMPTZ NOT NULL,
    CONSTRAINT dispatch_attempt_unique_number UNIQUE (task_id, attempt_number),
    CONSTRAINT dispatch_attempt_duration_non_negative CHECK (duration_millis >= 0),
    CONSTRAINT dispatch_attempt_outcome_known
        CHECK (outcome IN ('SUCCEEDED', 'FAILED', 'CANCELLED', 'REQUEUED')),
    CONSTRAINT dispatch_attempt_ordered CHECK (finished_at >= started_at)
);

CREATE INDEX IF NOT EXISTS dispatch_attempt_task_idx
    ON dispatch_attempt (task_id, attempt_number);
CREATE INDEX IF NOT EXISTS dispatch_attempt_configuration_idx
    ON dispatch_attempt (configuration_version, finished_at);

CREATE TABLE IF NOT EXISTS ab_run (
    correlation_id        VARCHAR(64) PRIMARY KEY,
    task_input_reference  VARCHAR(256) NOT NULL,
    configuration_version VARCHAR(64) NOT NULL REFERENCES configuration_window (configuration_version),
    started_at            TIMESTAMPTZ NOT NULL,
    finished_at           TIMESTAMPTZ
);

CREATE TABLE IF NOT EXISTS ab_arm_outcome (
    correlation_id        VARCHAR(64) NOT NULL REFERENCES ab_run (correlation_id),
    arm                   VARCHAR(16) NOT NULL,
    worker_id             VARCHAR(128) NOT NULL,
    duration_millis       BIGINT NOT NULL,
    outcome               VARCHAR(32) NOT NULL,
    recorded_at           TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT ab_arm_outcome_pk PRIMARY KEY (correlation_id, arm),
    CONSTRAINT ab_arm_outcome_arm_known CHECK (arm IN ('CONTROL', 'TREATMENT')),
    CONSTRAINT ab_arm_outcome_duration_non_negative CHECK (duration_millis >= 0),
    CONSTRAINT ab_arm_outcome_outcome_known
        CHECK (outcome IN ('SUCCEEDED', 'FAILED', 'CANCELLED'))
);
