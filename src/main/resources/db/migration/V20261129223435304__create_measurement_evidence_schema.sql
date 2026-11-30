-- Measurement evidence schema: pool dispatch attempts and Shadow A/B outcomes.
-- Role: BARCAN-TAG-08. Invariants: atomicity (single migration), referential
-- integrity (FK), typed storage (CHECK/UNIQUE), idempotent re-application.

CREATE TABLE IF NOT EXISTS task_identity (
    task_identity_id   VARCHAR(64)  PRIMARY KEY,
    task_input_ref     VARCHAR(128) NOT NULL,
    created_at         TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT uq_task_identity_input_ref UNIQUE (task_input_ref)
);

CREATE TABLE IF NOT EXISTS configuration_window (
    config_version     VARCHAR(64)  PRIMARY KEY,
    window_started_at  TIMESTAMP WITH TIME ZONE NOT NULL,
    window_closed_at   TIMESTAMP WITH TIME ZONE NULL,
    CONSTRAINT ck_configuration_window_order
        CHECK (window_closed_at IS NULL OR window_closed_at >= window_started_at)
);

CREATE TABLE IF NOT EXISTS dispatch_attempt (
    attempt_id         VARCHAR(64)  PRIMARY KEY,
    task_identity_id   VARCHAR(64)  NOT NULL,
    worker_id          VARCHAR(64)  NOT NULL,
    config_version     VARCHAR(64)  NOT NULL,
    attempt_ordinal    INTEGER      NOT NULL,
    started_at         TIMESTAMP WITH TIME ZONE NOT NULL,
    duration_millis    BIGINT       NOT NULL,
    outcome            VARCHAR(16)  NOT NULL,
    CONSTRAINT fk_dispatch_attempt_task
        FOREIGN KEY (task_identity_id) REFERENCES task_identity (task_identity_id),
    CONSTRAINT fk_dispatch_attempt_config
        FOREIGN KEY (config_version) REFERENCES configuration_window (config_version),
    CONSTRAINT ck_dispatch_attempt_duration CHECK (duration_millis >= 0),
    CONSTRAINT ck_dispatch_attempt_ordinal CHECK (attempt_ordinal >= 1),
    CONSTRAINT ck_dispatch_attempt_outcome
        CHECK (outcome IN ('SUCCEEDED', 'FAILED', 'ABANDONED')),
    CONSTRAINT uq_dispatch_attempt_ordinal
        UNIQUE (task_identity_id, attempt_ordinal)
);

CREATE INDEX IF NOT EXISTS ix_dispatch_attempt_config
    ON dispatch_attempt (config_version, started_at);
CREATE INDEX IF NOT EXISTS ix_dispatch_attempt_task
    ON dispatch_attempt (task_identity_id);

CREATE TABLE IF NOT EXISTS ab_run (
    correlation_id     VARCHAR(64)  PRIMARY KEY,
    task_identity_id   VARCHAR(64)  NOT NULL,
    task_input_ref     VARCHAR(128) NOT NULL,
    config_version     VARCHAR(64)  NOT NULL,
    started_at         TIMESTAMP WITH TIME ZONE NOT NULL,
    CONSTRAINT fk_ab_run_task
        FOREIGN KEY (task_identity_id) REFERENCES task_identity (task_identity_id),
    CONSTRAINT fk_ab_run_config
        FOREIGN KEY (config_version) REFERENCES configuration_window (config_version)
);

CREATE TABLE IF NOT EXISTS ab_arm_outcome (
    correlation_id     VARCHAR(64)  NOT NULL,
    arm                VARCHAR(8)   NOT NULL,
    worker_id          VARCHAR(64)  NOT NULL,
    duration_millis    BIGINT       NOT NULL,
    outcome            VARCHAR(16)  NOT NULL,
    recorded_at        TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT fk_ab_arm_outcome_run
        FOREIGN KEY (correlation_id) REFERENCES ab_run (correlation_id),
    CONSTRAINT ck_ab_arm_outcome_arm CHECK (arm IN ('A', 'B')),
    CONSTRAINT ck_ab_arm_outcome_duration CHECK (duration_millis >= 0),
    CONSTRAINT ck_ab_arm_outcome_outcome
        CHECK (outcome IN ('SUCCEEDED', 'FAILED', 'ABANDONED')),
    CONSTRAINT uq_ab_arm_outcome_arm UNIQUE (correlation_id, arm)
);

CREATE INDEX IF NOT EXISTS ix_ab_arm_outcome_config
    ON ab_arm_outcome (correlation_id);
