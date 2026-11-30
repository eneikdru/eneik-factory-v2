-- Measurement evidence schema: pool dispatch attempts and Shadow A/B arm outcomes.
-- Reserved orchestrator version V20261129223435304. Idempotent DDL only; no destructive operations.

CREATE TABLE IF NOT EXISTS measurement_task_identity (
    task_identity_id   VARCHAR(64)  PRIMARY KEY,
    task_input_ref     VARCHAR(255) NOT NULL,
    created_at         TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE IF NOT EXISTS measurement_configuration_version (
    config_version     VARCHAR(64)  PRIMARY KEY,
    window_started_at  TIMESTAMP WITH TIME ZONE NOT NULL,
    window_closed_at   TIMESTAMP WITH TIME ZONE,
    CONSTRAINT chk_config_window_order
        CHECK (window_closed_at IS NULL OR window_closed_at >= window_started_at)
);

CREATE TABLE IF NOT EXISTS measurement_dispatch_attempt (
    attempt_id         VARCHAR(64)  PRIMARY KEY,
    task_identity_id   VARCHAR(64)  NOT NULL,
    worker_id          VARCHAR(128) NOT NULL,
    config_version     VARCHAR(64)  NOT NULL,
    attempt_ordinal    INTEGER      NOT NULL,
    started_at         TIMESTAMP WITH TIME ZONE NOT NULL,
    finished_at        TIMESTAMP WITH TIME ZONE,
    duration_millis    BIGINT,
    outcome            VARCHAR(32)  NOT NULL,
    CONSTRAINT fk_dispatch_task_identity
        FOREIGN KEY (task_identity_id) REFERENCES measurement_task_identity (task_identity_id),
    CONSTRAINT fk_dispatch_config_version
        FOREIGN KEY (config_version) REFERENCES measurement_configuration_version (config_version),
    CONSTRAINT chk_dispatch_outcome
        CHECK (outcome IN ('COMPLETED', 'FAILED', 'REQUEUED')),
    CONSTRAINT chk_dispatch_duration
        CHECK (duration_millis IS NULL OR duration_millis >= 0),
    CONSTRAINT uq_dispatch_task_ordinal
        UNIQUE (task_identity_id, attempt_ordinal)
);

CREATE INDEX IF NOT EXISTS idx_dispatch_config_version
    ON measurement_dispatch_attempt (config_version);

CREATE INDEX IF NOT EXISTS idx_dispatch_task_identity
    ON measurement_dispatch_attempt (task_identity_id);

CREATE TABLE IF NOT EXISTS measurement_ab_arm_outcome (
    arm_outcome_id     VARCHAR(64)  PRIMARY KEY,
    correlation_id     VARCHAR(64)  NOT NULL,
    task_identity_id   VARCHAR(64)  NOT NULL,
    arm                VARCHAR(8)   NOT NULL,
    attempt_id         VARCHAR(64)  NOT NULL,
    config_version     VARCHAR(64)  NOT NULL,
    outcome            VARCHAR(32)  NOT NULL,
    recorded_at        TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT fk_ab_task_identity
        FOREIGN KEY (task_identity_id) REFERENCES measurement_task_identity (task_identity_id),
    CONSTRAINT fk_ab_attempt
        FOREIGN KEY (attempt_id) REFERENCES measurement_dispatch_attempt (attempt_id),
    CONSTRAINT fk_ab_config_version
        FOREIGN KEY (config_version) REFERENCES measurement_configuration_version (config_version),
    CONSTRAINT chk_ab_arm
        CHECK (arm IN ('A', 'B')),
    CONSTRAINT chk_ab_outcome
        CHECK (outcome IN ('COMPLETED', 'FAILED')),
    CONSTRAINT uq_ab_correlation_arm
        UNIQUE (correlation_id, arm)
);

CREATE INDEX IF NOT EXISTS idx_ab_correlation_id
    ON measurement_ab_arm_outcome (correlation_id);
