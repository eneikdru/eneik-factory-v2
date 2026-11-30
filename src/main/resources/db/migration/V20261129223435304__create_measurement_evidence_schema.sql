-- Measurement evidence schema: pool dispatch attempts and Shadow A/B arm outcomes.
-- Reserved Flyway version V20261129223435304 (orchestrator-assigned, unique by construction).
-- Idempotent DDL: safe to re-run against a database that already has these objects.

CREATE TABLE IF NOT EXISTS configuration_window (
    configuration_version VARCHAR(128) PRIMARY KEY,
    opened_at             TIMESTAMP WITH TIME ZONE NOT NULL,
    closed_at             TIMESTAMP WITH TIME ZONE,
    complete              BOOLEAN NOT NULL DEFAULT FALSE
);

CREATE TABLE IF NOT EXISTS pool_dispatch_attempt (
    attempt_id            BIGSERIAL PRIMARY KEY,
    task_identity         VARCHAR(128) NOT NULL,
    worker_id             VARCHAR(128) NOT NULL,
    configuration_version VARCHAR(128) NOT NULL,
    started_at            TIMESTAMP WITH TIME ZONE NOT NULL,
    finished_at           TIMESTAMP WITH TIME ZONE,
    duration_millis       BIGINT,
    outcome               VARCHAR(32),
    attempt_number        INTEGER NOT NULL DEFAULT 1,
    CONSTRAINT fk_pool_dispatch_attempt_configuration
        FOREIGN KEY (configuration_version) REFERENCES configuration_window (configuration_version),
    CONSTRAINT ck_pool_dispatch_attempt_outcome
        CHECK (outcome IS NULL OR outcome IN ('SUCCEEDED', 'FAILED', 'CANCELLED', 'TIMED_OUT')),
    CONSTRAINT ck_pool_dispatch_attempt_duration
        CHECK (duration_millis IS NULL OR duration_millis >= 0)
);

CREATE INDEX IF NOT EXISTS ix_pool_dispatch_attempt_task_identity
    ON pool_dispatch_attempt (task_identity);

CREATE INDEX IF NOT EXISTS ix_pool_dispatch_attempt_configuration
    ON pool_dispatch_attempt (configuration_version);

CREATE TABLE IF NOT EXISTS ab_arm_outcome (
    arm_outcome_id        BIGSERIAL PRIMARY KEY,
    correlation_id        VARCHAR(128) NOT NULL,
    task_input_reference  VARCHAR(256) NOT NULL,
    arm                   VARCHAR(16) NOT NULL,
    worker_id             VARCHAR(128) NOT NULL,
    configuration_version VARCHAR(128) NOT NULL,
    started_at            TIMESTAMP WITH TIME ZONE NOT NULL,
    finished_at           TIMESTAMP WITH TIME ZONE,
    duration_millis       BIGINT,
    outcome               VARCHAR(32),
    CONSTRAINT fk_ab_arm_outcome_configuration
        FOREIGN KEY (configuration_version) REFERENCES configuration_window (configuration_version),
    CONSTRAINT ck_ab_arm_outcome_arm
        CHECK (arm IN ('A', 'B')),
    CONSTRAINT ck_ab_arm_outcome_outcome
        CHECK (outcome IS NULL OR outcome IN ('SUCCEEDED', 'FAILED', 'CANCELLED', 'TIMED_OUT')),
    CONSTRAINT ck_ab_arm_outcome_duration
        CHECK (duration_millis IS NULL OR duration_millis >= 0),
    CONSTRAINT uq_ab_arm_outcome_correlation_arm
        UNIQUE (correlation_id, arm)
);

CREATE INDEX IF NOT EXISTS ix_ab_arm_outcome_correlation
    ON ab_arm_outcome (correlation_id);

CREATE INDEX IF NOT EXISTS ix_ab_arm_outcome_configuration
    ON ab_arm_outcome (configuration_version);
