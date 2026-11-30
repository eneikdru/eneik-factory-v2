-- Measurement evidence schema: pool dispatch attempts and Shadow A/B outcomes.
-- Every dispatch/outcome is stored with the configuration version in force so that
-- scoring and calibration operate on evidence rather than impressions.

-- Configuration windows: a version is only usable for calibration once the window
-- is complete (closed_at set). Calibration queries must join on complete windows.
CREATE TABLE measurement_config_window (
    config_version   VARCHAR(64)  NOT NULL,
    opened_at        TIMESTAMP    NOT NULL,
    closed_at        TIMESTAMP    NULL,
    description      VARCHAR(512) NULL,
    CONSTRAINT pk_measurement_config_window PRIMARY KEY (config_version),
    CONSTRAINT ck_measurement_config_window_order CHECK (closed_at IS NULL OR closed_at >= opened_at)
);

-- Task identity: one row per logical task, independent of how many workers attempt it.
-- Requeued attempts after a worker failure all reference the same task_id.
CREATE TABLE measurement_task_identity (
    task_id          VARCHAR(64)  NOT NULL,
    task_input_ref   VARCHAR(512) NOT NULL,
    created_at       TIMESTAMP    NOT NULL,
    CONSTRAINT pk_measurement_task_identity PRIMARY KEY (task_id)
);

-- Dispatch attempts: one row per worker attempt (including Shadow A/B arms).
-- correlation_id groups the two arms of a Shadow A/B run; both arms share the
-- same task_id, hence the identical task input reference.
CREATE TABLE measurement_dispatch_attempt (
    attempt_id       VARCHAR(64)  NOT NULL,
    task_id          VARCHAR(64)  NOT NULL,
    correlation_id   VARCHAR(64)  NOT NULL,
    arm              VARCHAR(16)  NOT NULL,
    worker_id        VARCHAR(64)  NOT NULL,
    config_version   VARCHAR(64)  NOT NULL,
    attempt_no       INTEGER      NOT NULL,
    started_at       TIMESTAMP    NOT NULL,
    finished_at      TIMESTAMP    NULL,
    duration_ms      BIGINT       NULL,
    outcome          VARCHAR(16)  NULL,
    CONSTRAINT pk_measurement_dispatch_attempt PRIMARY KEY (attempt_id),
    CONSTRAINT fk_measurement_dispatch_attempt_task
        FOREIGN KEY (task_id) REFERENCES measurement_task_identity (task_id),
    CONSTRAINT fk_measurement_dispatch_attempt_config
        FOREIGN KEY (config_version) REFERENCES measurement_config_window (config_version),
    CONSTRAINT ck_measurement_dispatch_attempt_arm
        CHECK (arm IN ('SINGLE', 'SHADOW_A', 'SHADOW_B')),
    CONSTRAINT ck_measurement_dispatch_attempt_outcome
        CHECK (outcome IS NULL OR outcome IN ('COMPLETED', 'FAILED', 'REQUEUED')),
    CONSTRAINT ck_measurement_dispatch_attempt_attempt_no CHECK (attempt_no >= 1),
    CONSTRAINT ck_measurement_dispatch_attempt_duration CHECK (duration_ms IS NULL OR duration_ms >= 0),
    CONSTRAINT ck_measurement_dispatch_attempt_finish_order
        CHECK (finished_at IS NULL OR finished_at >= started_at),
    CONSTRAINT uq_measurement_dispatch_attempt_task_attempt UNIQUE (task_id, attempt_no)
);

CREATE INDEX ix_measurement_dispatch_attempt_correlation
    ON measurement_dispatch_attempt (correlation_id);
CREATE INDEX ix_measurement_dispatch_attempt_config
    ON measurement_dispatch_attempt (config_version);
CREATE INDEX ix_measurement_dispatch_attempt_task
    ON measurement_dispatch_attempt (task_id);
