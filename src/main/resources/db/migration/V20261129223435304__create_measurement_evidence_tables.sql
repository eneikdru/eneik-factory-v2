-- Measurement evidence baseline: pool dispatch attempts and Shadow A/B arm outcomes.
-- Version reserved by the orchestrator; idempotent so it coexists with sibling
-- branches that carry other files at the same version number.

CREATE TABLE IF NOT EXISTS dispatch_attempt (
    attempt_id            BIGSERIAL    PRIMARY KEY,
    task_identity         VARCHAR(128) NOT NULL,
    correlation_id        VARCHAR(128) NOT NULL,
    worker_id             VARCHAR(128) NOT NULL,
    pool_name             VARCHAR(64)  NOT NULL,
    configuration_version VARCHAR(64)  NOT NULL,
    task_input_ref        VARCHAR(256) NOT NULL,
    attempt_number        INTEGER      NOT NULL,
    started_at            TIMESTAMPTZ  NOT NULL,
    finished_at           TIMESTAMPTZ,
    duration_millis       BIGINT,
    outcome               VARCHAR(32),
    failure_reason        TEXT,
    config_window_started_at TIMESTAMPTZ NOT NULL,
    config_window_closed_at  TIMESTAMPTZ,
    CONSTRAINT dispatch_attempt_outcome_chk
        CHECK (outcome IS NULL OR outcome IN ('SUCCEEDED','FAILED','CANCELLED','REQUEUED')),
    CONSTRAINT dispatch_attempt_attempt_number_chk
        CHECK (attempt_number >= 1),
    CONSTRAINT dispatch_attempt_duration_chk
        CHECK (duration_millis IS NULL OR duration_millis >= 0),
    CONSTRAINT dispatch_attempt_terminal_chk
        CHECK ((outcome IS NULL AND finished_at IS NULL AND duration_millis IS NULL)
            OR (outcome IS NOT NULL AND finished_at IS NOT NULL AND duration_millis IS NOT NULL))
);

CREATE UNIQUE INDEX IF NOT EXISTS ux_dispatch_attempt_task_attempt
    ON dispatch_attempt (task_identity, attempt_number);

CREATE INDEX IF NOT EXISTS ix_dispatch_attempt_correlation
    ON dispatch_attempt (correlation_id);

CREATE INDEX IF NOT EXISTS ix_dispatch_attempt_task_identity
    ON dispatch_attempt (task_identity);

CREATE INDEX IF NOT EXISTS ix_dispatch_attempt_config_window
    ON dispatch_attempt (configuration_version, config_window_started_at, config_window_closed_at);

CREATE TABLE IF NOT EXISTS ab_arm_outcome (
    arm_outcome_id        BIGSERIAL    PRIMARY KEY,
    correlation_id        VARCHAR(128) NOT NULL,
    task_input_ref        VARCHAR(256) NOT NULL,
    arm                   VARCHAR(16)  NOT NULL,
    worker_id             VARCHAR(128) NOT NULL,
    configuration_version VARCHAR(64)  NOT NULL,
    attempt_id            BIGINT       REFERENCES dispatch_attempt (attempt_id),
    started_at            TIMESTAMPTZ  NOT NULL,
    finished_at           TIMESTAMPTZ,
    duration_millis       BIGINT,
    outcome               VARCHAR(32),
    score                 DOUBLE PRECISION,
    config_window_started_at TIMESTAMPTZ NOT NULL,
    config_window_closed_at  TIMESTAMPTZ,
    CONSTRAINT ab_arm_outcome_arm_chk
        CHECK (arm IN ('CONTROL','TREATMENT')),
    CONSTRAINT ab_arm_outcome_outcome_chk
        CHECK (outcome IS NULL OR outcome IN ('SUCCEEDED','FAILED','CANCELLED')),
    CONSTRAINT ab_arm_outcome_duration_chk
        CHECK (duration_millis IS NULL OR duration_millis >= 0),
    CONSTRAINT ab_arm_outcome_terminal_chk
        CHECK ((outcome IS NULL AND finished_at IS NULL AND duration_millis IS NULL)
            OR (outcome IS NOT NULL AND finished_at IS NOT NULL AND duration_millis IS NOT NULL))
);

CREATE UNIQUE INDEX IF NOT EXISTS ux_ab_arm_outcome_correlation_arm
    ON ab_arm_outcome (correlation_id, arm);

CREATE INDEX IF NOT EXISTS ix_ab_arm_outcome_task_input_ref
    ON ab_arm_outcome (task_input_ref);

CREATE INDEX IF NOT EXISTS ix_ab_arm_outcome_config_window
    ON ab_arm_outcome (configuration_version, config_window_started_at, config_window_closed_at);
