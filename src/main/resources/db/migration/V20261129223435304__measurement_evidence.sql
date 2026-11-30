-- Measurement evidence baseline: pool dispatch telemetry and Shadow A/B outcomes.
-- Every record carries the configuration version in force at dispatch time so that
-- scoring and calibration operate on evidence rather than impressions.

-- ---------------------------------------------------------------------------
-- Configuration windows: a named, versioned snapshot of the weighting config.
-- A window is 'complete' only once closed_at is set; calibration queries must
-- read exclusively from complete windows (see v_measurement_complete_window).
-- ---------------------------------------------------------------------------
CREATE TABLE measurement_config_window (
    config_version   VARCHAR(64)  NOT NULL,
    opened_at        TIMESTAMP    NOT NULL,
    closed_at        TIMESTAMP    NULL,
    description      VARCHAR(512) NULL,
    CONSTRAINT pk_measurement_config_window PRIMARY KEY (config_version),
    CONSTRAINT ck_measurement_config_window_closed_after_opened
        CHECK (closed_at IS NULL OR closed_at >= opened_at)
);

-- ---------------------------------------------------------------------------
-- Task identity: one row per logical task, stable across requeues/retries.
-- ---------------------------------------------------------------------------
CREATE TABLE measurement_task (
    task_id          VARCHAR(64)  NOT NULL,
    task_input_ref   VARCHAR(256) NOT NULL,
    created_at       TIMESTAMP    NOT NULL,
    CONSTRAINT pk_measurement_task PRIMARY KEY (task_id)
);

-- ---------------------------------------------------------------------------
-- Dispatch attempts: one row per worker execution of a task.
-- Append-only: a requeued task produces a NEW attempt row linked to the same
-- task_id, so both attempts remain visible under one task identity.
-- ---------------------------------------------------------------------------
CREATE TABLE measurement_dispatch_attempt (
    attempt_id       BIGINT       NOT NULL AUTO_INCREMENT,
    task_id          VARCHAR(64)  NOT NULL,
    attempt_no       INT          NOT NULL,
    worker_id        VARCHAR(128) NOT NULL,
    config_version   VARCHAR(64)  NOT NULL,
    started_at       TIMESTAMP    NOT NULL,
    finished_at      TIMESTAMP    NULL,
    duration_ms      BIGINT       NULL,
    outcome          VARCHAR(16)  NOT NULL,
    CONSTRAINT pk_measurement_dispatch_attempt PRIMARY KEY (attempt_id),
    CONSTRAINT uq_measurement_dispatch_attempt_task_no UNIQUE (task_id, attempt_no),
    CONSTRAINT fk_measurement_dispatch_attempt_task
        FOREIGN KEY (task_id) REFERENCES measurement_task (task_id),
    CONSTRAINT fk_measurement_dispatch_attempt_config
        FOREIGN KEY (config_version) REFERENCES measurement_config_window (config_version),
    CONSTRAINT ck_measurement_dispatch_attempt_outcome
        CHECK (outcome IN ('SUCCESS', 'FAILURE', 'TIMEOUT', 'CANCELLED')),
    CONSTRAINT ck_measurement_dispatch_attempt_attempt_no
        CHECK (attempt_no >= 1),
    CONSTRAINT ck_measurement_dispatch_attempt_duration
        CHECK (duration_ms IS NULL OR duration_ms >= 0),
    CONSTRAINT ck_measurement_dispatch_attempt_finished
        CHECK (finished_at IS NULL OR finished_at >= started_at)
);

CREATE INDEX ix_measurement_dispatch_attempt_task
    ON measurement_dispatch_attempt (task_id);
CREATE INDEX ix_measurement_dispatch_attempt_config
    ON measurement_dispatch_attempt (config_version);
CREATE INDEX ix_measurement_dispatch_attempt_worker
    ON measurement_dispatch_attempt (worker_id);

-- ---------------------------------------------------------------------------
-- Shadow A/B runs: both arms share one correlation id and the identical task
-- input reference, so the two outcomes are directly comparable.
-- ---------------------------------------------------------------------------
CREATE TABLE measurement_ab_run (
    ab_run_id        BIGINT       NOT NULL AUTO_INCREMENT,
    correlation_id   VARCHAR(64)  NOT NULL,
    task_input_ref   VARCHAR(256) NOT NULL,
    config_version   VARCHAR(64)  NOT NULL,
    created_at       TIMESTAMP    NOT NULL,
    CONSTRAINT pk_measurement_ab_run PRIMARY KEY (ab_run_id),
    CONSTRAINT uq_measurement_ab_run_correlation UNIQUE (correlation_id),
    CONSTRAINT fk_measurement_ab_run_config
        FOREIGN KEY (config_version) REFERENCES measurement_config_window (config_version)
);

CREATE TABLE measurement_ab_arm_outcome (
    arm_outcome_id   BIGINT       NOT NULL AUTO_INCREMENT,
    ab_run_id        BIGINT       NOT NULL,
    arm              VARCHAR(8)   NOT NULL,
    worker_id        VARCHAR(128) NOT NULL,
    started_at       TIMESTAMP    NOT NULL,
    finished_at      TIMESTAMP    NULL,
    duration_ms      BIGINT       NULL,
    outcome          VARCHAR(16)  NOT NULL,
    CONSTRAINT pk_measurement_ab_arm_outcome PRIMARY KEY (arm_outcome_id),
    CONSTRAINT uq_measurement_ab_arm_outcome_run_arm UNIQUE (ab_run_id, arm),
    CONSTRAINT fk_measurement_ab_arm_outcome_run
        FOREIGN KEY (ab_run_id) REFERENCES measurement_ab_run (ab_run_id),
    CONSTRAINT ck_measurement_ab_arm_outcome_arm
        CHECK (arm IN ('A', 'B')),
    CONSTRAINT ck_measurement_ab_arm_outcome_outcome
        CHECK (outcome IN ('SUCCESS', 'FAILURE', 'TIMEOUT', 'CANCELLED')),
    CONSTRAINT ck_measurement_ab_arm_outcome_duration
        CHECK (duration_ms IS NULL OR duration_ms >= 0),
    CONSTRAINT ck_measurement_ab_arm_outcome_finished
        CHECK (finished_at IS NULL OR finished_at >= started_at)
);

CREATE INDEX ix_measurement_ab_arm_outcome_run
    ON measurement_ab_arm_outcome (ab_run_id);

-- ---------------------------------------------------------------------------
-- Calibration read surface: only records whose configuration window is
-- complete (closed_at IS NOT NULL) are exposed. Incomplete windows are
-- deliberately invisible to calibration so partial evidence cannot bias weights.
-- ---------------------------------------------------------------------------
CREATE VIEW v_measurement_complete_window AS
SELECT
    d.attempt_id     AS attempt_id,
    d.task_id        AS task_id,
    d.attempt_no     AS attempt_no,
    d.worker_id      AS worker_id,
    d.config_version AS config_version,
    d.started_at     AS started_at,
    d.finished_at    AS finished_at,
    d.duration_ms    AS duration_ms,
    d.outcome        AS outcome
FROM measurement_dispatch_attempt d
JOIN measurement_config_window c
    ON c.config_version = d.config_version
WHERE c.closed_at IS NOT NULL;
