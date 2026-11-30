-- Measurement evidence schema for pool dispatch and Shadow A/B runs.
-- Stores every dispatch attempt with its worker id, duration, outcome and the
-- configuration version in force, so scoring and calibration operate on
-- recorded evidence rather than impressions.

-- One row per logical task identity. Requeues after worker failure create new
-- attempts that all reference the same task identity row.
CREATE TABLE measurement_task (
    task_id            VARCHAR(64)  NOT NULL,
    task_input_ref     VARCHAR(255) NOT NULL,
    created_at         TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT pk_measurement_task PRIMARY KEY (task_id)
);

-- One row per dispatch attempt of a task on a worker.
CREATE TABLE measurement_dispatch_attempt (
    attempt_id             BIGINT       NOT NULL AUTO_INCREMENT,
    task_id                VARCHAR(64)  NOT NULL,
    attempt_number         INT          NOT NULL,
    worker_id              VARCHAR(128) NOT NULL,
    outcome                VARCHAR(16)  NOT NULL,
    duration_millis        BIGINT       NOT NULL,
    configuration_version  VARCHAR(64)  NOT NULL,
    started_at             TIMESTAMP    NOT NULL,
    finished_at            TIMESTAMP    NOT NULL,
    CONSTRAINT pk_measurement_dispatch_attempt PRIMARY KEY (attempt_id),
    CONSTRAINT fk_measurement_dispatch_attempt_task
        FOREIGN KEY (task_id) REFERENCES measurement_task (task_id),
    CONSTRAINT uq_measurement_dispatch_attempt_task_number
        UNIQUE (task_id, attempt_number),
    CONSTRAINT ck_measurement_dispatch_attempt_outcome
        CHECK (outcome IN ('COMPLETED', 'FAILED')),
    CONSTRAINT ck_measurement_dispatch_attempt_duration
        CHECK (duration_millis >= 0)
);

CREATE INDEX ix_measurement_dispatch_attempt_config
    ON measurement_dispatch_attempt (configuration_version, finished_at);

-- One row per arm of a Shadow A/B run. Both arms of a run share the same
-- correlation id and the same task input reference.
CREATE TABLE measurement_ab_arm (
    arm_id                 BIGINT       NOT NULL AUTO_INCREMENT,
    correlation_id         VARCHAR(64)  NOT NULL,
    task_id                VARCHAR(64)  NOT NULL,
    task_input_ref         VARCHAR(255) NOT NULL,
    arm                    VARCHAR(8)   NOT NULL,
    worker_id              VARCHAR(128) NOT NULL,
    outcome                VARCHAR(16)  NOT NULL,
    duration_millis        BIGINT       NOT NULL,
    configuration_version  VARCHAR(64)  NOT NULL,
    finished_at            TIMESTAMP    NOT NULL,
    CONSTRAINT pk_measurement_ab_arm PRIMARY KEY (arm_id),
    CONSTRAINT fk_measurement_ab_arm_task
        FOREIGN KEY (task_id) REFERENCES measurement_task (task_id),
    CONSTRAINT uq_measurement_ab_arm_correlation_arm
        UNIQUE (correlation_id, arm),
    CONSTRAINT ck_measurement_ab_arm_arm
        CHECK (arm IN ('A', 'B')),
    CONSTRAINT ck_measurement_ab_arm_outcome
        CHECK (outcome IN ('COMPLETED', 'FAILED')),
    CONSTRAINT ck_measurement_ab_arm_duration
        CHECK (duration_millis >= 0)
);

CREATE INDEX ix_measurement_ab_arm_config
    ON measurement_ab_arm (configuration_version, finished_at);
