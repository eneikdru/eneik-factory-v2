-- Measurement evidence schema: pool dispatch attempts and Shadow A/B arm outcomes.
-- Reserved orchestrator version V20261129223435304 (unique by construction).
-- Additive only: no destructive statements, no drops of pre-existing objects.

CREATE TABLE IF NOT EXISTS pool_dispatch_attempt (
    id                  BIGSERIAL    PRIMARY KEY,
    task_identity       VARCHAR(128) NOT NULL,
    correlation_id      VARCHAR(128) NOT NULL,
    attempt_no          INTEGER      NOT NULL,
    worker_id           VARCHAR(128) NOT NULL,
    duration_millis     BIGINT       NOT NULL,
    outcome             VARCHAR(32)  NOT NULL,
    config_version      VARCHAR(64)  NOT NULL,
    task_input_ref      VARCHAR(256) NOT NULL,
    requeued_from_id    BIGINT       NULL,
    recorded_at         TIMESTAMPTZ  NOT NULL DEFAULT now(),
    CONSTRAINT ck_pool_dispatch_attempt_outcome
        CHECK (outcome IN ('COMPLETED', 'FAILED', 'REQUEUED', 'CANCELLED')),
    CONSTRAINT ck_pool_dispatch_attempt_duration
        CHECK (duration_millis >= 0),
    CONSTRAINT ck_pool_dispatch_attempt_no
        CHECK (attempt_no >= 1),
    CONSTRAINT fk_pool_dispatch_attempt_requeue
        FOREIGN KEY (requeued_from_id) REFERENCES pool_dispatch_attempt (id),
    CONSTRAINT uq_pool_dispatch_attempt_identity_no
        UNIQUE (task_identity, attempt_no)
);

CREATE INDEX IF NOT EXISTS ix_pool_dispatch_attempt_task_identity
    ON pool_dispatch_attempt (task_identity);

CREATE INDEX IF NOT EXISTS ix_pool_dispatch_attempt_correlation
    ON pool_dispatch_attempt (correlation_id);

CREATE INDEX IF NOT EXISTS ix_pool_dispatch_attempt_config_window
    ON pool_dispatch_attempt (config_version, recorded_at);

CREATE TABLE IF NOT EXISTS ab_arm_outcome (
    id                  BIGSERIAL    PRIMARY KEY,
    correlation_id      VARCHAR(128) NOT NULL,
    arm                 VARCHAR(16)  NOT NULL,
    task_identity       VARCHAR(128) NOT NULL,
    task_input_ref      VARCHAR(256) NOT NULL,
    worker_id           VARCHAR(128) NOT NULL,
    duration_millis     BIGINT       NOT NULL,
    outcome             VARCHAR(32)  NOT NULL,
    config_version      VARCHAR(64)  NOT NULL,
    recorded_at         TIMESTAMPTZ  NOT NULL DEFAULT now(),
    CONSTRAINT ck_ab_arm_outcome_arm
        CHECK (arm IN ('A', 'B')),
    CONSTRAINT ck_ab_arm_outcome_outcome
        CHECK (outcome IN ('COMPLETED', 'FAILED', 'REQUEUED', 'CANCELLED')),
    CONSTRAINT ck_ab_arm_outcome_duration
        CHECK (duration_millis >= 0),
    CONSTRAINT uq_ab_arm_outcome_correlation_arm
        UNIQUE (correlation_id, arm)
);

CREATE INDEX IF NOT EXISTS ix_ab_arm_outcome_correlation
    ON ab_arm_outcome (correlation_id);

CREATE INDEX IF NOT EXISTS ix_ab_arm_outcome_config_window
    ON ab_arm_outcome (config_version, recorded_at);

CREATE TABLE IF NOT EXISTS config_window (
    config_version      VARCHAR(64)  PRIMARY KEY,
    opened_at           TIMESTAMPTZ  NOT NULL,
    closed_at           TIMESTAMPTZ  NULL,
    CONSTRAINT ck_config_window_order
        CHECK (closed_at IS NULL OR closed_at >= opened_at)
);
