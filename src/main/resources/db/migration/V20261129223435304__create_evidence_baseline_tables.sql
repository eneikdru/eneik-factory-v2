-- Evidence baseline: pool dispatch attempts and Shadow A/B arm outcomes.
-- Every dispatch and every A/B arm outcome is stored together with the
-- configuration version in force, so scoring and calibration operate on
-- recorded evidence rather than impressions.

CREATE TABLE IF NOT EXISTS pool_dispatch_attempt (
    id                    BIGSERIAL    PRIMARY KEY,
    task_identity         VARCHAR(128) NOT NULL,
    correlation_id        VARCHAR(128) NOT NULL,
    task_input_ref        VARCHAR(256) NOT NULL,
    worker_id             VARCHAR(128) NOT NULL,
    attempt_number        INTEGER      NOT NULL,
    outcome               VARCHAR(32)  NOT NULL,
    duration_millis       BIGINT       NOT NULL,
    config_version        VARCHAR(64)  NOT NULL,
    config_window_start   TIMESTAMPTZ  NOT NULL,
    config_window_end     TIMESTAMPTZ  NOT NULL,
    recorded_at           TIMESTAMPTZ  NOT NULL DEFAULT now(),
    CONSTRAINT pool_dispatch_attempt_outcome_chk
        CHECK (outcome IN ('COMPLETED', 'FAILED', 'REQUEUED')),
    CONSTRAINT pool_dispatch_attempt_attempt_chk
        CHECK (attempt_number >= 1),
    CONSTRAINT pool_dispatch_attempt_duration_chk
        CHECK (duration_millis >= 0),
    CONSTRAINT pool_dispatch_attempt_window_chk
        CHECK (config_window_end >= config_window_start)
);

CREATE INDEX IF NOT EXISTS idx_pool_dispatch_attempt_task_identity
    ON pool_dispatch_attempt (task_identity);

CREATE INDEX IF NOT EXISTS idx_pool_dispatch_attempt_correlation
    ON pool_dispatch_attempt (correlation_id);

CREATE INDEX IF NOT EXISTS idx_pool_dispatch_attempt_config_window
    ON pool_dispatch_attempt (config_version, config_window_start, config_window_end);

CREATE TABLE IF NOT EXISTS ab_arm_outcome (
    id                    BIGSERIAL    PRIMARY KEY,
    correlation_id        VARCHAR(128) NOT NULL,
    task_input_ref        VARCHAR(256) NOT NULL,
    arm                   VARCHAR(16)  NOT NULL,
    worker_id             VARCHAR(128) NOT NULL,
    outcome               VARCHAR(32)  NOT NULL,
    duration_millis       BIGINT       NOT NULL,
    config_version        VARCHAR(64)  NOT NULL,
    config_window_start   TIMESTAMPTZ  NOT NULL,
    config_window_end     TIMESTAMPTZ  NOT NULL,
    recorded_at           TIMESTAMPTZ  NOT NULL DEFAULT now(),
    CONSTRAINT ab_arm_outcome_arm_chk
        CHECK (arm IN ('A', 'B')),
    CONSTRAINT ab_arm_outcome_outcome_chk
        CHECK (outcome IN ('COMPLETED', 'FAILED')),
    CONSTRAINT ab_arm_outcome_duration_chk
        CHECK (duration_millis >= 0),
    CONSTRAINT ab_arm_outcome_window_chk
        CHECK (config_window_end >= config_window_start),
    CONSTRAINT ab_arm_outcome_correlation_arm_uniq
        UNIQUE (correlation_id, arm)
);

CREATE INDEX IF NOT EXISTS idx_ab_arm_outcome_correlation
    ON ab_arm_outcome (correlation_id);

CREATE INDEX IF NOT EXISTS idx_ab_arm_outcome_config_window
    ON ab_arm_outcome (config_version, config_window_start, config_window_end);
