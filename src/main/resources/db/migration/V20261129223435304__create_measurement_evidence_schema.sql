-- Measurement evidence baseline: pool dispatch attempts and Shadow A/B outcomes.
-- BARCAN-TAG-08 slice: every pool dispatch and A/B outcome is stored with the
-- configuration version in force, so scoring and calibration operate on evidence.

CREATE TABLE IF NOT EXISTS pool_dispatch_attempt (
    id                    BIGSERIAL    PRIMARY KEY,
    task_identity         VARCHAR(128) NOT NULL,
    attempt_number        INTEGER      NOT NULL,
    worker_id             VARCHAR(128) NOT NULL,
    duration_millis       BIGINT       NOT NULL,
    outcome               VARCHAR(32)  NOT NULL,
    config_version        VARCHAR(64)  NOT NULL,
    config_window_id      VARCHAR(64)  NOT NULL,
    task_input_ref        VARCHAR(256) NOT NULL,
    correlation_id        VARCHAR(128),
    requeued_from_attempt INTEGER,
    recorded_at           TIMESTAMPTZ  NOT NULL DEFAULT now(),
    CONSTRAINT pool_dispatch_attempt_outcome_chk
        CHECK (outcome IN ('COMPLETED', 'FAILED', 'CANCELLED', 'TIMED_OUT')),
    CONSTRAINT pool_dispatch_attempt_duration_chk
        CHECK (duration_millis >= 0),
    CONSTRAINT pool_dispatch_attempt_number_chk
        CHECK (attempt_number >= 1),
    CONSTRAINT pool_dispatch_attempt_identity_uniq
        UNIQUE (task_identity, attempt_number)
);

CREATE INDEX IF NOT EXISTS idx_pool_dispatch_attempt_task_identity
    ON pool_dispatch_attempt (task_identity);

CREATE INDEX IF NOT EXISTS idx_pool_dispatch_attempt_config_window
    ON pool_dispatch_attempt (config_window_id, recorded_at);

CREATE INDEX IF NOT EXISTS idx_pool_dispatch_attempt_correlation
    ON pool_dispatch_attempt (correlation_id);

CREATE TABLE IF NOT EXISTS ab_arm_outcome (
    id                 BIGSERIAL    PRIMARY KEY,
    correlation_id     VARCHAR(128) NOT NULL,
    arm                VARCHAR(16)  NOT NULL,
    task_input_ref     VARCHAR(256) NOT NULL,
    worker_id          VARCHAR(128) NOT NULL,
    duration_millis    BIGINT       NOT NULL,
    outcome            VARCHAR(32)  NOT NULL,
    config_version     VARCHAR(64)  NOT NULL,
    config_window_id   VARCHAR(64)  NOT NULL,
    recorded_at        TIMESTAMPTZ  NOT NULL DEFAULT now(),
    CONSTRAINT ab_arm_outcome_arm_chk
        CHECK (arm IN ('A', 'B')),
    CONSTRAINT ab_arm_outcome_outcome_chk
        CHECK (outcome IN ('COMPLETED', 'FAILED', 'CANCELLED', 'TIMED_OUT')),
    CONSTRAINT ab_arm_outcome_duration_chk
        CHECK (duration_millis >= 0),
    CONSTRAINT ab_arm_outcome_correlation_arm_uniq
        UNIQUE (correlation_id, arm)
);

CREATE INDEX IF NOT EXISTS idx_ab_arm_outcome_correlation
    ON ab_arm_outcome (correlation_id);

CREATE INDEX IF NOT EXISTS idx_ab_arm_outcome_config_window
    ON ab_arm_outcome (config_window_id, recorded_at);
