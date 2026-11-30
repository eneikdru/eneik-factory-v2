-- Measurement evidence schema: pool dispatch telemetry and Shadow A/B outcomes.
-- Every record carries the configuration version in force so scoring and
-- calibration operate on evidence rather than impressions.

CREATE TABLE measurement_config_window (
    config_version   VARCHAR(64)  NOT NULL,
    window_started_at TIMESTAMPTZ NOT NULL,
    window_closed_at  TIMESTAMPTZ,
    is_complete      BOOLEAN      NOT NULL DEFAULT FALSE,
    CONSTRAINT pk_measurement_config_window PRIMARY KEY (config_version),
    CONSTRAINT ck_measurement_config_window_order
        CHECK (window_closed_at IS NULL OR window_closed_at >= window_started_at),
    CONSTRAINT ck_measurement_config_window_complete
        CHECK ((is_complete = FALSE) OR (window_closed_at IS NOT NULL))
);

CREATE TABLE measurement_task_identity (
    task_id          VARCHAR(128) NOT NULL,
    task_input_ref   VARCHAR(256) NOT NULL,
    created_at       TIMESTAMPTZ  NOT NULL DEFAULT now(),
    CONSTRAINT pk_measurement_task_identity PRIMARY KEY (task_id)
);

CREATE TABLE measurement_dispatch_attempt (
    attempt_id       BIGSERIAL    NOT NULL,
    task_id          VARCHAR(128) NOT NULL,
    worker_id        VARCHAR(128) NOT NULL,
    config_version   VARCHAR(64)  NOT NULL,
    attempt_ordinal  INTEGER      NOT NULL,
    outcome          VARCHAR(16)  NOT NULL,
    duration_ms      BIGINT       NOT NULL,
    started_at       TIMESTAMPTZ  NOT NULL,
    finished_at      TIMESTAMPTZ  NOT NULL,
    CONSTRAINT pk_measurement_dispatch_attempt PRIMARY KEY (attempt_id),
    CONSTRAINT fk_measurement_dispatch_attempt_task
        FOREIGN KEY (task_id) REFERENCES measurement_task_identity (task_id),
    CONSTRAINT fk_measurement_dispatch_attempt_config
        FOREIGN KEY (config_version) REFERENCES measurement_config_window (config_version),
    CONSTRAINT uq_measurement_dispatch_attempt_ordinal
        UNIQUE (task_id, attempt_ordinal),
    CONSTRAINT ck_measurement_dispatch_attempt_outcome
        CHECK (outcome IN ('COMPLETED', 'FAILED')),
    CONSTRAINT ck_measurement_dispatch_attempt_duration
        CHECK (duration_ms >= 0),
    CONSTRAINT ck_measurement_dispatch_attempt_order
        CHECK (finished_at >= started_at)
);

CREATE INDEX ix_measurement_dispatch_attempt_config
    ON measurement_dispatch_attempt (config_version, started_at);

CREATE TABLE measurement_ab_run (
    run_id           BIGSERIAL    NOT NULL,
    correlation_id   VARCHAR(128) NOT NULL,
    task_id          VARCHAR(128) NOT NULL,
    task_input_ref   VARCHAR(256) NOT NULL,
    config_version   VARCHAR(64)  NOT NULL,
    created_at       TIMESTAMPTZ  NOT NULL DEFAULT now(),
    CONSTRAINT pk_measurement_ab_run PRIMARY KEY (run_id),
    CONSTRAINT fk_measurement_ab_run_task
        FOREIGN KEY (task_id) REFERENCES measurement_task_identity (task_id),
    CONSTRAINT fk_measurement_ab_run_config
        FOREIGN KEY (config_version) REFERENCES measurement_config_window (config_version),
    CONSTRAINT uq_measurement_ab_run_correlation UNIQUE (correlation_id)
);

CREATE TABLE measurement_ab_arm_outcome (
    arm_outcome_id   BIGSERIAL    NOT NULL,
    run_id           BIGINT       NOT NULL,
    arm              VARCHAR(16)  NOT NULL,
    worker_id        VARCHAR(128) NOT NULL,
    outcome          VARCHAR(16)  NOT NULL,
    duration_ms      BIGINT       NOT NULL,
    recorded_at      TIMESTAMPTZ  NOT NULL DEFAULT now(),
    CONSTRAINT pk_measurement_ab_arm_outcome PRIMARY KEY (arm_outcome_id),
    CONSTRAINT fk_measurement_ab_arm_outcome_run
        FOREIGN KEY (run_id) REFERENCES measurement_ab_run (run_id),
    CONSTRAINT uq_measurement_ab_arm_outcome_arm UNIQUE (run_id, arm),
    CONSTRAINT ck_measurement_ab_arm_outcome_arm
        CHECK (arm IN ('CONTROL', 'TREATMENT')),
    CONSTRAINT ck_measurement_ab_arm_outcome_outcome
        CHECK (outcome IN ('COMPLETED', 'FAILED')),
    CONSTRAINT ck_measurement_ab_arm_outcome_duration
        CHECK (duration_ms >= 0)
);

-- Calibration reads only complete configuration windows.
CREATE VIEW measurement_calibration_evidence AS
SELECT
    d.attempt_id,
    d.task_id,
    d.worker_id,
    d.config_version,
    d.outcome,
    d.duration_ms,
    d.started_at
FROM measurement_dispatch_attempt d
JOIN measurement_config_window w
  ON w.config_version = d.config_version
WHERE w.is_complete = TRUE;
