-- Measurement evidence schema: pool dispatch attempts and Shadow A/B runs.
-- Every record carries the configuration version in force so calibration can
-- restrict itself to complete configuration windows.

CREATE TABLE dispatch_attempt (
    id                    BIGSERIAL    PRIMARY KEY,
    task_identity         VARCHAR(128) NOT NULL,
    correlation_id        VARCHAR(128) NOT NULL,
    worker_id             VARCHAR(128) NOT NULL,
    configuration_version VARCHAR(64)  NOT NULL,
    attempt_number        INTEGER      NOT NULL,
    outcome               VARCHAR(16)  NOT NULL,
    duration_ms           BIGINT       NOT NULL,
    started_at            TIMESTAMPTZ  NOT NULL,
    finished_at           TIMESTAMPTZ  NOT NULL,
    CONSTRAINT dispatch_attempt_outcome_chk
        CHECK (outcome IN ('COMPLETED', 'FAILED', 'REQUEUED')),
    CONSTRAINT dispatch_attempt_duration_chk
        CHECK (duration_ms >= 0),
    CONSTRAINT dispatch_attempt_attempt_number_chk
        CHECK (attempt_number >= 1),
    CONSTRAINT dispatch_attempt_window_chk
        CHECK (finished_at >= started_at),
    CONSTRAINT dispatch_attempt_identity_attempt_uq
        UNIQUE (task_identity, attempt_number)
);

CREATE INDEX dispatch_attempt_task_identity_idx
    ON dispatch_attempt (task_identity);

CREATE INDEX dispatch_attempt_correlation_idx
    ON dispatch_attempt (correlation_id);

CREATE INDEX dispatch_attempt_config_window_idx
    ON dispatch_attempt (configuration_version, finished_at);

CREATE TABLE ab_run (
    id                    BIGSERIAL    PRIMARY KEY,
    correlation_id        VARCHAR(128) NOT NULL,
    task_identity         VARCHAR(128) NOT NULL,
    task_input_ref        VARCHAR(256) NOT NULL,
    arm                   VARCHAR(16)  NOT NULL,
    worker_id             VARCHAR(128) NOT NULL,
    configuration_version VARCHAR(64)  NOT NULL,
    outcome               VARCHAR(16)  NOT NULL,
    duration_ms           BIGINT       NOT NULL,
    started_at            TIMESTAMPTZ  NOT NULL,
    finished_at           TIMESTAMPTZ  NOT NULL,
    CONSTRAINT ab_run_arm_chk
        CHECK (arm IN ('CONTROL', 'TREATMENT')),
    CONSTRAINT ab_run_outcome_chk
        CHECK (outcome IN ('COMPLETED', 'FAILED')),
    CONSTRAINT ab_run_duration_chk
        CHECK (duration_ms >= 0),
    CONSTRAINT ab_run_window_chk
        CHECK (finished_at >= started_at),
    CONSTRAINT ab_run_correlation_arm_uq
        UNIQUE (correlation_id, arm)
);

CREATE INDEX ab_run_correlation_idx
    ON ab_run (correlation_id);

CREATE INDEX ab_run_task_identity_idx
    ON ab_run (task_identity);

CREATE INDEX ab_run_config_window_idx
    ON ab_run (configuration_version, finished_at);
