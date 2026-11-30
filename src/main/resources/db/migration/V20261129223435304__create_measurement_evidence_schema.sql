-- Measurement evidence schema: pool dispatch attempts and Shadow A/B outcomes.
-- Idempotent by construction: sibling branches reserve this same version for
-- evidence tables, so every object is created only if absent.

CREATE TABLE IF NOT EXISTS pool_dispatch_attempt (
    attempt_id            BIGSERIAL    PRIMARY KEY,
    task_identity         VARCHAR(128) NOT NULL,
    attempt_number        INTEGER      NOT NULL,
    worker_id             VARCHAR(128) NOT NULL,
    duration_millis       BIGINT       NOT NULL,
    outcome               VARCHAR(32)  NOT NULL,
    configuration_version VARCHAR(128) NOT NULL,
    started_at            TIMESTAMPTZ  NOT NULL,
    finished_at           TIMESTAMPTZ  NOT NULL,
    CONSTRAINT pool_dispatch_attempt_outcome_chk
        CHECK (outcome IN ('COMPLETED', 'FAILED', 'REQUEUED')),
    CONSTRAINT pool_dispatch_attempt_duration_chk
        CHECK (duration_millis >= 0),
    CONSTRAINT pool_dispatch_attempt_number_chk
        CHECK (attempt_number >= 1),
    CONSTRAINT pool_dispatch_attempt_identity_number_uq
        UNIQUE (task_identity, attempt_number)
);

CREATE INDEX IF NOT EXISTS pool_dispatch_attempt_identity_idx
    ON pool_dispatch_attempt (task_identity);

CREATE INDEX IF NOT EXISTS pool_dispatch_attempt_config_idx
    ON pool_dispatch_attempt (configuration_version, finished_at);

CREATE TABLE IF NOT EXISTS ab_arm_outcome (
    outcome_id            BIGSERIAL    PRIMARY KEY,
    correlation_id        VARCHAR(128) NOT NULL,
    arm                   VARCHAR(16)  NOT NULL,
    task_input_reference  VARCHAR(256) NOT NULL,
    worker_id             VARCHAR(128) NOT NULL,
    duration_millis       BIGINT       NOT NULL,
    outcome               VARCHAR(32)  NOT NULL,
    configuration_version VARCHAR(128) NOT NULL,
    recorded_at           TIMESTAMPTZ  NOT NULL,
    CONSTRAINT ab_arm_outcome_arm_chk
        CHECK (arm IN ('A', 'B')),
    CONSTRAINT ab_arm_outcome_outcome_chk
        CHECK (outcome IN ('COMPLETED', 'FAILED')),
    CONSTRAINT ab_arm_outcome_duration_chk
        CHECK (duration_millis >= 0),
    CONSTRAINT ab_arm_outcome_correlation_arm_uq
        UNIQUE (correlation_id, arm)
);

CREATE INDEX IF NOT EXISTS ab_arm_outcome_correlation_idx
    ON ab_arm_outcome (correlation_id);

CREATE INDEX IF NOT EXISTS ab_arm_outcome_config_idx
    ON ab_arm_outcome (configuration_version, recorded_at);
