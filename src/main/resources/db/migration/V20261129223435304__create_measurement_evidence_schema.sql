-- Measurement evidence schema for pool dispatch and Shadow A/B outcomes.
-- Every dispatch attempt and every A/B arm outcome is stored together with the
-- configuration version that was in force, so scoring and calibration operate
-- on evidence rather than impressions.

CREATE TABLE measurement_task_identity (
    task_id           VARCHAR(64)  NOT NULL,
    task_input_ref    VARCHAR(128) NOT NULL,
    created_at        TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT pk_measurement_task_identity PRIMARY KEY (task_id)
);

CREATE TABLE measurement_configuration_window (
    config_version    VARCHAR(64)  NOT NULL,
    window_started_at TIMESTAMP    NOT NULL,
    window_closed_at  TIMESTAMP    NULL,
    is_complete       BOOLEAN      NOT NULL DEFAULT FALSE,
    CONSTRAINT pk_measurement_configuration_window PRIMARY KEY (config_version),
    CONSTRAINT ck_measurement_configuration_window_closed
        CHECK (window_closed_at IS NULL OR window_closed_at >= window_started_at)
);

CREATE TABLE measurement_dispatch_attempt (
    attempt_id        VARCHAR(64)  NOT NULL,
    task_id           VARCHAR(64)  NOT NULL,
    worker_id         VARCHAR(64)  NOT NULL,
    config_version    VARCHAR(64)  NOT NULL,
    attempt_ordinal   INTEGER      NOT NULL,
    started_at        TIMESTAMP    NOT NULL,
    finished_at       TIMESTAMP    NULL,
    duration_ms       BIGINT       NULL,
    outcome           VARCHAR(16)  NOT NULL,
    CONSTRAINT pk_measurement_dispatch_attempt PRIMARY KEY (attempt_id),
    CONSTRAINT fk_measurement_dispatch_attempt_task
        FOREIGN KEY (task_id) REFERENCES measurement_task_identity (task_id),
    CONSTRAINT fk_measurement_dispatch_attempt_config
        FOREIGN KEY (config_version) REFERENCES measurement_configuration_window (config_version),
    CONSTRAINT uq_measurement_dispatch_attempt_ordinal UNIQUE (task_id, attempt_ordinal),
    CONSTRAINT ck_measurement_dispatch_attempt_outcome
        CHECK (outcome IN ('COMPLETED', 'FAILED', 'REQUEUED')),
    CONSTRAINT ck_measurement_dispatch_attempt_duration
        CHECK (duration_ms IS NULL OR duration_ms >= 0)
);

CREATE INDEX ix_measurement_dispatch_attempt_config
    ON measurement_dispatch_attempt (config_version, started_at);

CREATE TABLE measurement_ab_run (
    correlation_id    VARCHAR(64)  NOT NULL,
    task_input_ref    VARCHAR(128) NOT NULL,
    config_version    VARCHAR(64)  NOT NULL,
    started_at        TIMESTAMP    NOT NULL,
    finished_at       TIMESTAMP    NULL,
    CONSTRAINT pk_measurement_ab_run PRIMARY KEY (correlation_id),
    CONSTRAINT fk_measurement_ab_run_config
        FOREIGN KEY (config_version) REFERENCES measurement_configuration_window (config_version)
);

CREATE TABLE measurement_ab_arm_outcome (
    correlation_id    VARCHAR(64)  NOT NULL,
    arm               VARCHAR(8)   NOT NULL,
    attempt_id        VARCHAR(64)  NOT NULL,
    outcome           VARCHAR(16)  NOT NULL,
    CONSTRAINT pk_measurement_ab_arm_outcome PRIMARY KEY (correlation_id, arm),
    CONSTRAINT fk_measurement_ab_arm_outcome_run
        FOREIGN KEY (correlation_id) REFERENCES measurement_ab_run (correlation_id),
    CONSTRAINT fk_measurement_ab_arm_outcome_attempt
        FOREIGN KEY (attempt_id) REFERENCES measurement_dispatch_attempt (attempt_id),
    CONSTRAINT ck_measurement_ab_arm_outcome_arm
        CHECK (arm IN ('A', 'B')),
    CONSTRAINT ck_measurement_ab_arm_outcome_outcome
        CHECK (outcome IN ('COMPLETED', 'FAILED'))
);
