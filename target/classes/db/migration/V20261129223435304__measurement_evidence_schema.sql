-- Measurement evidence schema for pool dispatch and A/B calibration.
-- Stores every dispatch outcome with the configuration version in force,
-- links requeued attempts to a single task identity, and keeps A/B arms
-- under one correlation id with an identical task input reference.

CREATE TABLE measurement_config_version (
    config_version   VARCHAR(64)  PRIMARY KEY,
    created_at       TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    window_started_at TIMESTAMP   NULL,
    window_closed_at  TIMESTAMP   NULL
);

CREATE TABLE measurement_task_identity (
    task_identity_id VARCHAR(64)  PRIMARY KEY,
    task_input_ref   VARCHAR(255) NOT NULL,
    created_at       TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE measurement_dispatch_attempt (
    attempt_id       VARCHAR(64)  PRIMARY KEY,
    task_identity_id VARCHAR(64)  NOT NULL,
    worker_id        VARCHAR(128) NOT NULL,
    config_version   VARCHAR(64)  NOT NULL,
    correlation_id   VARCHAR(64)  NULL,
    ab_arm           VARCHAR(16)  NULL,
    attempt_number   INTEGER      NOT NULL,
    started_at       TIMESTAMP    NOT NULL,
    duration_ms      BIGINT       NULL,
    outcome          VARCHAR(32)  NOT NULL,
    CONSTRAINT fk_attempt_task FOREIGN KEY (task_identity_id)
        REFERENCES measurement_task_identity (task_identity_id),
    CONSTRAINT fk_attempt_config FOREIGN KEY (config_version)
        REFERENCES measurement_config_version (config_version),
    CONSTRAINT ck_attempt_outcome CHECK (outcome IN ('RUNNING','SUCCEEDED','FAILED','REQUEUED')),
    CONSTRAINT ck_attempt_ab_arm CHECK (ab_arm IS NULL OR ab_arm IN ('A','B')),
    CONSTRAINT uq_attempt_task_number UNIQUE (task_identity_id, attempt_number)
);

CREATE INDEX idx_attempt_config_version ON measurement_dispatch_attempt (config_version);
CREATE INDEX idx_attempt_correlation ON measurement_dispatch_attempt (correlation_id);
CREATE INDEX idx_attempt_task_identity ON measurement_dispatch_attempt (task_identity_id);
