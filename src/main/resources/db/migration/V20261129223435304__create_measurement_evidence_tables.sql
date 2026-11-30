-- Measurement evidence baseline: pool dispatch attempts and Shadow A/B arm outcomes.
-- Every dispatch and every A/B outcome is stored with the configuration version in force
-- so that scoring and calibration operate on evidence rather than impressions.

CREATE TABLE IF NOT EXISTS configuration_window (
    configuration_version VARCHAR(64) PRIMARY KEY,
    opened_at             TIMESTAMP WITH TIME ZONE NOT NULL,
    closed_at             TIMESTAMP WITH TIME ZONE,
    complete              BOOLEAN NOT NULL DEFAULT FALSE,
    CONSTRAINT configuration_window_closed_after_open
        CHECK (closed_at IS NULL OR closed_at >= opened_at)
);

CREATE TABLE IF NOT EXISTS pool_dispatch_attempt (
    attempt_id            BIGSERIAL PRIMARY KEY,
    task_identity         VARCHAR(128) NOT NULL,
    attempt_ordinal       INTEGER NOT NULL,
    worker_id             VARCHAR(128) NOT NULL,
    configuration_version VARCHAR(64) NOT NULL,
    correlation_id        VARCHAR(128),
    task_input_ref        VARCHAR(256) NOT NULL,
    started_at            TIMESTAMP WITH TIME ZONE NOT NULL,
    finished_at           TIMESTAMP WITH TIME ZONE,
    duration_millis       BIGINT,
    outcome               VARCHAR(32) NOT NULL,
    CONSTRAINT pool_dispatch_attempt_outcome_valid
        CHECK (outcome IN ('SUCCEEDED', 'FAILED', 'ABANDONED')),
    CONSTRAINT pool_dispatch_attempt_duration_non_negative
        CHECK (duration_millis IS NULL OR duration_millis >= 0),
    CONSTRAINT pool_dispatch_attempt_ordinal_positive
        CHECK (attempt_ordinal >= 1),
    CONSTRAINT pool_dispatch_attempt_configuration_fk
        FOREIGN KEY (configuration_version) REFERENCES configuration_window (configuration_version),
    CONSTRAINT pool_dispatch_attempt_task_ordinal_unique
        UNIQUE (task_identity, attempt_ordinal)
);

CREATE INDEX IF NOT EXISTS idx_pool_dispatch_attempt_task_identity
    ON pool_dispatch_attempt (task_identity);

CREATE INDEX IF NOT EXISTS idx_pool_dispatch_attempt_correlation
    ON pool_dispatch_attempt (correlation_id);

CREATE INDEX IF NOT EXISTS idx_pool_dispatch_attempt_configuration
    ON pool_dispatch_attempt (configuration_version);

CREATE TABLE IF NOT EXISTS ab_arm_outcome (
    arm_outcome_id        BIGSERIAL PRIMARY KEY,
    correlation_id        VARCHAR(128) NOT NULL,
    arm                   VARCHAR(16) NOT NULL,
    task_input_ref        VARCHAR(256) NOT NULL,
    dispatch_attempt_id   BIGINT NOT NULL,
    configuration_version VARCHAR(64) NOT NULL,
    outcome               VARCHAR(32) NOT NULL,
    score                 DOUBLE PRECISION,
    recorded_at           TIMESTAMP WITH TIME ZONE NOT NULL,
    CONSTRAINT ab_arm_outcome_arm_valid
        CHECK (arm IN ('CONTROL', 'TREATMENT')),
    CONSTRAINT ab_arm_outcome_outcome_valid
        CHECK (outcome IN ('SUCCEEDED', 'FAILED', 'ABANDONED')),
    CONSTRAINT ab_arm_outcome_dispatch_attempt_fk
        FOREIGN KEY (dispatch_attempt_id) REFERENCES pool_dispatch_attempt (attempt_id),
    CONSTRAINT ab_arm_outcome_configuration_fk
        FOREIGN KEY (configuration_version) REFERENCES configuration_window (configuration_version),
    CONSTRAINT ab_arm_outcome_correlation_arm_unique
        UNIQUE (correlation_id, arm)
);

CREATE INDEX IF NOT EXISTS idx_ab_arm_outcome_correlation
    ON ab_arm_outcome (correlation_id);

CREATE INDEX IF NOT EXISTS idx_ab_arm_outcome_configuration
    ON ab_arm_outcome (configuration_version);
