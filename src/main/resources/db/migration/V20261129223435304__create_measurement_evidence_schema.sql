-- Measurement evidence schema: pool dispatch attempts and A/B arm outcomes.
-- Reserved Flyway version V20261129223435304 (orchestrator-assigned, unique by construction).
-- Idempotent DDL: safe if a sibling branch already created these tables.

CREATE TABLE IF NOT EXISTS dispatch_attempt (
    id                  BIGSERIAL PRIMARY KEY,
    task_identity       VARCHAR(128) NOT NULL,
    correlation_id      VARCHAR(128) NOT NULL,
    attempt_number      INTEGER      NOT NULL,
    worker_id           VARCHAR(128) NOT NULL,
    duration_millis     BIGINT       NOT NULL,
    outcome             VARCHAR(32)  NOT NULL,
    config_version      VARCHAR(64)  NOT NULL,
    task_input_ref      VARCHAR(256) NOT NULL,
    recorded_at         TIMESTAMPTZ  NOT NULL DEFAULT now(),
    CONSTRAINT dispatch_attempt_outcome_chk
        CHECK (outcome IN ('COMPLETED', 'FAILED', 'REQUEUED', 'CANCELLED')),
    CONSTRAINT dispatch_attempt_duration_chk
        CHECK (duration_millis >= 0),
    CONSTRAINT dispatch_attempt_number_chk
        CHECK (attempt_number >= 1),
    CONSTRAINT dispatch_attempt_unique_attempt
        UNIQUE (task_identity, attempt_number)
);

CREATE INDEX IF NOT EXISTS idx_dispatch_attempt_task_identity
    ON dispatch_attempt (task_identity);

CREATE INDEX IF NOT EXISTS idx_dispatch_attempt_correlation
    ON dispatch_attempt (correlation_id);

CREATE INDEX IF NOT EXISTS idx_dispatch_attempt_config_window
    ON dispatch_attempt (config_version, recorded_at);

CREATE TABLE IF NOT EXISTS ab_arm_outcome (
    id                  BIGSERIAL PRIMARY KEY,
    correlation_id      VARCHAR(128) NOT NULL,
    arm                 VARCHAR(16)  NOT NULL,
    task_input_ref      VARCHAR(256) NOT NULL,
    worker_id           VARCHAR(128) NOT NULL,
    duration_millis     BIGINT       NOT NULL,
    outcome             VARCHAR(32)  NOT NULL,
    config_version      VARCHAR(64)  NOT NULL,
    recorded_at         TIMESTAMPTZ  NOT NULL DEFAULT now(),
    CONSTRAINT ab_arm_outcome_arm_chk
        CHECK (arm IN ('A', 'B')),
    CONSTRAINT ab_arm_outcome_outcome_chk
        CHECK (outcome IN ('COMPLETED', 'FAILED', 'CANCELLED')),
    CONSTRAINT ab_arm_outcome_duration_chk
        CHECK (duration_millis >= 0),
    CONSTRAINT ab_arm_outcome_unique_arm
        UNIQUE (correlation_id, arm)
);

CREATE INDEX IF NOT EXISTS idx_ab_arm_outcome_correlation
    ON ab_arm_outcome (correlation_id);

CREATE INDEX IF NOT EXISTS idx_ab_arm_outcome_config_window
    ON ab_arm_outcome (config_version, recorded_at);
