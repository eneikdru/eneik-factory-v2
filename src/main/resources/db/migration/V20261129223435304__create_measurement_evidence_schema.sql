-- Measurement evidence schema: pool dispatch attempts and Shadow A/B arm outcomes.
-- Every row carries the configuration version in force and a task input reference
-- so that scoring and calibration operate on recorded evidence, not impressions.

CREATE TABLE IF NOT EXISTS pool_dispatch_attempt (
    id                    BIGSERIAL    PRIMARY KEY,
    task_identity         VARCHAR(128) NOT NULL,
    attempt_number        INTEGER      NOT NULL CHECK (attempt_number >= 1),
    worker_id             VARCHAR(128) NOT NULL,
    duration_millis       BIGINT       NOT NULL CHECK (duration_millis >= 0),
    outcome               VARCHAR(32)  NOT NULL,
    configuration_version VARCHAR(64)  NOT NULL,
    task_input_reference  VARCHAR(256) NOT NULL,
    correlation_id        VARCHAR(128) NOT NULL,
    recorded_at           TIMESTAMPTZ  NOT NULL DEFAULT now(),
    CONSTRAINT uq_pool_dispatch_attempt_task_ordinal
        UNIQUE (task_identity, attempt_number),
    CONSTRAINT uq_pool_dispatch_attempt_correlation_worker_ordinal
        UNIQUE (correlation_id, worker_id, attempt_number)
);

CREATE INDEX IF NOT EXISTS ix_pool_dispatch_attempt_config_window
    ON pool_dispatch_attempt (configuration_version, recorded_at);

CREATE INDEX IF NOT EXISTS ix_pool_dispatch_attempt_task_identity
    ON pool_dispatch_attempt (task_identity);

CREATE TABLE IF NOT EXISTS ab_arm_outcome (
    id                    BIGSERIAL    PRIMARY KEY,
    correlation_id        VARCHAR(128) NOT NULL,
    arm                   VARCHAR(16)  NOT NULL,
    task_identity         VARCHAR(128) NOT NULL,
    task_input_reference  VARCHAR(256) NOT NULL,
    worker_id             VARCHAR(128) NOT NULL,
    duration_millis       BIGINT       NOT NULL CHECK (duration_millis >= 0),
    outcome               VARCHAR(32)  NOT NULL,
    configuration_version VARCHAR(64)  NOT NULL,
    recorded_at           TIMESTAMPTZ  NOT NULL DEFAULT now(),
    CONSTRAINT ck_ab_arm_outcome_arm CHECK (arm IN ('A', 'B')),
    CONSTRAINT uq_ab_arm_outcome_correlation_arm UNIQUE (correlation_id, arm)
);

CREATE INDEX IF NOT EXISTS ix_ab_arm_outcome_correlation
    ON ab_arm_outcome (correlation_id);

CREATE INDEX IF NOT EXISTS ix_ab_arm_outcome_config_window
    ON ab_arm_outcome (configuration_version, recorded_at);
