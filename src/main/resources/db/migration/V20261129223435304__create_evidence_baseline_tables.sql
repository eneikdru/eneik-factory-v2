-- Evidence baseline: pool dispatch attempts and Shadow A/B arm outcomes.
-- BARCAN-TAG-08 storage contract for measurement evidence.
-- Idempotent by construction (IF NOT EXISTS) so re-application is a no-op.

CREATE TABLE IF NOT EXISTS dispatch_attempt (
    attempt_id            VARCHAR(64)  NOT NULL,
    task_identity         VARCHAR(128) NOT NULL,
    correlation_id        VARCHAR(128) NOT NULL,
    worker_id             VARCHAR(128) NOT NULL,
    attempt_ordinal       INTEGER      NOT NULL,
    outcome               VARCHAR(32)  NOT NULL,
    duration_millis       BIGINT       NOT NULL,
    config_version        VARCHAR(64)  NOT NULL,
    config_window_id      VARCHAR(64)  NOT NULL,
    task_input_ref        VARCHAR(256) NOT NULL,
    ab_arm                VARCHAR(16),
    recorded_at           TIMESTAMP    NOT NULL,
    CONSTRAINT pk_dispatch_attempt PRIMARY KEY (attempt_id),
    CONSTRAINT ck_dispatch_attempt_outcome
        CHECK (outcome IN ('COMPLETED', 'FAILED', 'REQUEUED', 'CANCELLED')),
    CONSTRAINT ck_dispatch_attempt_arm
        CHECK (ab_arm IS NULL OR ab_arm IN ('A', 'B')),
    CONSTRAINT ck_dispatch_attempt_duration
        CHECK (duration_millis >= 0),
    CONSTRAINT ck_dispatch_attempt_ordinal
        CHECK (attempt_ordinal >= 1)
);

-- Requeued attempts must be linkable to one task identity.
CREATE INDEX IF NOT EXISTS ix_dispatch_attempt_task_identity
    ON dispatch_attempt (task_identity, attempt_ordinal);

-- Shadow A/B: both arms share one correlation id and one task input reference.
CREATE INDEX IF NOT EXISTS ix_dispatch_attempt_correlation
    ON dispatch_attempt (correlation_id, ab_arm);

-- Calibration queries filter on complete configuration windows.
CREATE INDEX IF NOT EXISTS ix_dispatch_attempt_config_window
    ON dispatch_attempt (config_window_id, config_version);

CREATE TABLE IF NOT EXISTS ab_arm_outcome (
    outcome_id            VARCHAR(64)  NOT NULL,
    correlation_id        VARCHAR(128) NOT NULL,
    task_input_ref        VARCHAR(256) NOT NULL,
    arm                   VARCHAR(16)  NOT NULL,
    worker_id             VARCHAR(128) NOT NULL,
    outcome               VARCHAR(32)  NOT NULL,
    duration_millis       BIGINT       NOT NULL,
    config_version        VARCHAR(64)  NOT NULL,
    config_window_id      VARCHAR(64)  NOT NULL,
    recorded_at           TIMESTAMP    NOT NULL,
    CONSTRAINT pk_ab_arm_outcome PRIMARY KEY (outcome_id),
    CONSTRAINT uq_ab_arm_outcome_correlation_arm UNIQUE (correlation_id, arm),
    CONSTRAINT ck_ab_arm_outcome_arm
        CHECK (arm IN ('A', 'B')),
    CONSTRAINT ck_ab_arm_outcome_outcome
        CHECK (outcome IN ('COMPLETED', 'FAILED', 'CANCELLED')),
    CONSTRAINT ck_ab_arm_outcome_duration
        CHECK (duration_millis >= 0)
);

CREATE INDEX IF NOT EXISTS ix_ab_arm_outcome_task_input
    ON ab_arm_outcome (task_input_ref);

CREATE INDEX IF NOT EXISTS ix_ab_arm_outcome_config_window
    ON ab_arm_outcome (config_window_id, config_version);
