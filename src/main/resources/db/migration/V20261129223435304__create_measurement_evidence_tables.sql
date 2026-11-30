-- Measurement evidence baseline: pool dispatch attempts and Shadow A/B arm outcomes.
-- Every record carries the configuration version in force so scoring and
-- calibration operate on evidence rather than impressions.

CREATE TABLE IF NOT EXISTS dispatch_attempt (
    attempt_id            BIGSERIAL    PRIMARY KEY,
    task_identity         VARCHAR(128) NOT NULL,
    attempt_ordinal       INTEGER      NOT NULL,
    worker_id             VARCHAR(128) NOT NULL,
    duration_millis       BIGINT       NOT NULL,
    outcome               VARCHAR(32)  NOT NULL,
    config_version        VARCHAR(64)  NOT NULL,
    correlation_id        VARCHAR(128),
    task_input_ref        VARCHAR(256),
    recorded_at           TIMESTAMPTZ  NOT NULL DEFAULT now(),
    CONSTRAINT dispatch_attempt_outcome_chk
        CHECK (outcome IN ('SUCCEEDED', 'FAILED', 'REQUEUED', 'CANCELLED')),
    CONSTRAINT dispatch_attempt_duration_chk
        CHECK (duration_millis >= 0),
    CONSTRAINT dispatch_attempt_ordinal_chk
        CHECK (attempt_ordinal >= 1),
    CONSTRAINT dispatch_attempt_identity_ordinal_uq
        UNIQUE (task_identity, attempt_ordinal)
);

CREATE INDEX IF NOT EXISTS dispatch_attempt_task_identity_idx
    ON dispatch_attempt (task_identity);

CREATE INDEX IF NOT EXISTS dispatch_attempt_config_version_idx
    ON dispatch_attempt (config_version);

CREATE INDEX IF NOT EXISTS dispatch_attempt_correlation_idx
    ON dispatch_attempt (correlation_id);

CREATE TABLE IF NOT EXISTS ab_arm_outcome (
    outcome_id            BIGSERIAL    PRIMARY KEY,
    correlation_id        VARCHAR(128) NOT NULL,
    arm                   VARCHAR(16)  NOT NULL,
    task_input_ref        VARCHAR(256) NOT NULL,
    worker_id             VARCHAR(128) NOT NULL,
    duration_millis       BIGINT       NOT NULL,
    outcome               VARCHAR(32)  NOT NULL,
    config_version        VARCHAR(64)  NOT NULL,
    recorded_at           TIMESTAMPTZ  NOT NULL DEFAULT now(),
    CONSTRAINT ab_arm_outcome_arm_chk
        CHECK (arm IN ('CONTROL', 'TREATMENT')),
    CONSTRAINT ab_arm_outcome_outcome_chk
        CHECK (outcome IN ('SUCCEEDED', 'FAILED', 'CANCELLED')),
    CONSTRAINT ab_arm_outcome_duration_chk
        CHECK (duration_millis >= 0),
    CONSTRAINT ab_arm_outcome_correlation_arm_uq
        UNIQUE (correlation_id, arm)
);

CREATE INDEX IF NOT EXISTS ab_arm_outcome_correlation_idx
    ON ab_arm_outcome (correlation_id);

CREATE INDEX IF NOT EXISTS ab_arm_outcome_config_version_idx
    ON ab_arm_outcome (config_version);

CREATE TABLE IF NOT EXISTS config_window (
    config_version        VARCHAR(64)  PRIMARY KEY,
    opened_at             TIMESTAMPTZ  NOT NULL,
    closed_at             TIMESTAMPTZ,
    CONSTRAINT config_window_order_chk
        CHECK (closed_at IS NULL OR closed_at >= opened_at)
);
