-- Measurement storage for pool dispatch and A/B evidence.
-- Every dispatch attempt and every A/B arm outcome is stored together with the
-- configuration version that was in force at the time, so that scoring and
-- calibration operate on recorded evidence rather than impressions.

CREATE TABLE configuration_window (
    id                  BIGSERIAL    PRIMARY KEY,
    config_version      VARCHAR(64)  NOT NULL,
    opened_at           TIMESTAMPTZ  NOT NULL,
    closed_at           TIMESTAMPTZ  NULL,
    CONSTRAINT uq_configuration_window_version UNIQUE (config_version),
    CONSTRAINT ck_configuration_window_interval CHECK (closed_at IS NULL OR closed_at > opened_at)
);

CREATE TABLE dispatch_task (
    id                  BIGSERIAL    PRIMARY KEY,
    task_identity       VARCHAR(128) NOT NULL,
    task_input_ref      VARCHAR(256) NOT NULL,
    created_at          TIMESTAMPTZ  NOT NULL DEFAULT now(),
    CONSTRAINT uq_dispatch_task_identity UNIQUE (task_identity)
);

CREATE TABLE dispatch_attempt (
    id                  BIGSERIAL    PRIMARY KEY,
    task_id             BIGINT       NOT NULL,
    worker_id           VARCHAR(128) NOT NULL,
    attempt_no          INTEGER      NOT NULL,
    outcome             VARCHAR(16)  NOT NULL,
    duration_ms         BIGINT       NOT NULL,
    config_window_id    BIGINT       NOT NULL,
    started_at          TIMESTAMPTZ  NOT NULL,
    finished_at         TIMESTAMPTZ  NOT NULL,
    CONSTRAINT fk_dispatch_attempt_task FOREIGN KEY (task_id) REFERENCES dispatch_task (id),
    CONSTRAINT fk_dispatch_attempt_window FOREIGN KEY (config_window_id) REFERENCES configuration_window (id),
    CONSTRAINT uq_dispatch_attempt_task_attempt UNIQUE (task_id, attempt_no),
    CONSTRAINT ck_dispatch_attempt_outcome CHECK (outcome IN ('COMPLETED', 'FAILED')),
    CONSTRAINT ck_dispatch_attempt_duration CHECK (duration_ms >= 0),
    CONSTRAINT ck_dispatch_attempt_interval CHECK (finished_at >= started_at)
);

CREATE INDEX ix_dispatch_attempt_window ON dispatch_attempt (config_window_id);
CREATE INDEX ix_dispatch_attempt_worker ON dispatch_attempt (worker_id);

CREATE TABLE ab_run (
    id                  BIGSERIAL    PRIMARY KEY,
    correlation_id      VARCHAR(128) NOT NULL,
    task_input_ref      VARCHAR(256) NOT NULL,
    config_window_id    BIGINT       NOT NULL,
    created_at          TIMESTAMPTZ  NOT NULL DEFAULT now(),
    CONSTRAINT fk_ab_run_window FOREIGN KEY (config_window_id) REFERENCES configuration_window (id)
);

CREATE INDEX ix_ab_run_correlation ON ab_run (correlation_id);

CREATE TABLE ab_arm_outcome (
    id                  BIGSERIAL    PRIMARY KEY,
    ab_run_id           BIGINT       NOT NULL,
    arm                 VARCHAR(8)   NOT NULL,
    worker_id           VARCHAR(128) NOT NULL,
    outcome             VARCHAR(16)  NOT NULL,
    duration_ms         BIGINT       NOT NULL,
    CONSTRAINT fk_ab_arm_outcome_run FOREIGN KEY (ab_run_id) REFERENCES ab_run (id),
    CONSTRAINT uq_ab_arm_outcome_run_arm UNIQUE (ab_run_id, arm),
    CONSTRAINT ck_ab_arm_outcome_arm CHECK (arm IN ('A', 'B')),
    CONSTRAINT ck_ab_arm_outcome_outcome CHECK (outcome IN ('COMPLETED', 'FAILED')),
    CONSTRAINT ck_ab_arm_outcome_duration CHECK (duration_ms >= 0)
);
