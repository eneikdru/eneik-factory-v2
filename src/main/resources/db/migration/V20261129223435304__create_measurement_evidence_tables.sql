-- Measurement evidence baseline: pool dispatch attempts and Shadow A/B arm outcomes.
-- Every record carries the configuration version in force so calibration can
-- restrict itself to complete configuration windows.

CREATE TABLE pool_dispatch_attempt (
    id                    BIGSERIAL    PRIMARY KEY,
    task_identity         VARCHAR(128) NOT NULL,
    attempt_number        INTEGER      NOT NULL,
    worker_id             VARCHAR(128) NOT NULL,
    duration_millis       BIGINT       NOT NULL,
    outcome               VARCHAR(32)  NOT NULL,
    configuration_version VARCHAR(64)  NOT NULL,
    task_input_ref        VARCHAR(256) NOT NULL,
    correlation_id        VARCHAR(128),
    started_at            TIMESTAMPTZ  NOT NULL,
    finished_at           TIMESTAMPTZ  NOT NULL,
    CONSTRAINT pool_dispatch_attempt_outcome_chk
        CHECK (outcome IN ('COMPLETED', 'FAILED', 'REQUEUED')),
    CONSTRAINT pool_dispatch_attempt_duration_chk
        CHECK (duration_millis >= 0),
    CONSTRAINT pool_dispatch_attempt_attempt_chk
        CHECK (attempt_number >= 1),
    CONSTRAINT pool_dispatch_attempt_window_chk
        CHECK (finished_at >= started_at),
    CONSTRAINT pool_dispatch_attempt_identity_attempt_uq
        UNIQUE (task_identity, attempt_number)
);

CREATE INDEX pool_dispatch_attempt_identity_idx
    ON pool_dispatch_attempt (task_identity);

CREATE INDEX pool_dispatch_attempt_config_idx
    ON pool_dispatch_attempt (configuration_version, finished_at);

CREATE INDEX pool_dispatch_attempt_correlation_idx
    ON pool_dispatch_attempt (correlation_id)
    WHERE correlation_id IS NOT NULL;

CREATE TABLE ab_arm_outcome (
    id                    BIGSERIAL    PRIMARY KEY,
    correlation_id        VARCHAR(128) NOT NULL,
    arm                   VARCHAR(16)  NOT NULL,
    task_input_ref        VARCHAR(256) NOT NULL,
    worker_id             VARCHAR(128) NOT NULL,
    duration_millis       BIGINT       NOT NULL,
    outcome               VARCHAR(32)  NOT NULL,
    configuration_version VARCHAR(64)  NOT NULL,
    recorded_at           TIMESTAMPTZ  NOT NULL,
    CONSTRAINT ab_arm_outcome_arm_chk
        CHECK (arm IN ('CONTROL', 'TREATMENT')),
    CONSTRAINT ab_arm_outcome_outcome_chk
        CHECK (outcome IN ('COMPLETED', 'FAILED')),
    CONSTRAINT ab_arm_outcome_duration_chk
        CHECK (duration_millis >= 0),
    CONSTRAINT ab_arm_outcome_correlation_arm_uq
        UNIQUE (correlation_id, arm)
);

CREATE INDEX ab_arm_outcome_correlation_idx
    ON ab_arm_outcome (correlation_id);

CREATE INDEX ab_arm_outcome_config_idx
    ON ab_arm_outcome (configuration_version, recorded_at);
