-- Measurement evidence baseline: pool dispatch attempts and Shadow A/B arm outcomes.
-- BARCAN-TAG-08. Single consolidated migration at the orchestrator-reserved version.
-- Additive-only: CREATE TABLE IF NOT EXISTS / CREATE INDEX IF NOT EXISTS so this file
-- is idempotent and cannot collide with already-shipped sibling work.

-- A configuration window is the unit of calibration evidence. Calibration may only
-- read rows whose window is complete (closed_at IS NOT NULL).
CREATE TABLE IF NOT EXISTS measurement_configuration_window (
    config_version   VARCHAR(64)  NOT NULL,
    opened_at        TIMESTAMPTZ  NOT NULL,
    closed_at        TIMESTAMPTZ  NULL,
    CONSTRAINT pk_measurement_configuration_window PRIMARY KEY (config_version),
    CONSTRAINT ck_measurement_configuration_window_order
        CHECK (closed_at IS NULL OR closed_at >= opened_at)
);

-- Stable identity for a unit of dispatched work. A requeue after worker failure
-- reuses the same task_identity, so every attempt of one task is linked.
CREATE TABLE IF NOT EXISTS measurement_task_identity (
    task_identity    VARCHAR(128) NOT NULL,
    task_input_ref   VARCHAR(256) NOT NULL,
    created_at       TIMESTAMPTZ  NOT NULL DEFAULT now(),
    CONSTRAINT pk_measurement_task_identity PRIMARY KEY (task_identity)
);

-- One row per worker attempt at a task. Carries worker id, duration, outcome and
-- the configuration version in force at dispatch time.
CREATE TABLE IF NOT EXISTS measurement_dispatch_attempt (
    attempt_id       BIGSERIAL    PRIMARY KEY,
    task_identity    VARCHAR(128) NOT NULL,
    attempt_no       INTEGER      NOT NULL,
    worker_id        VARCHAR(128) NOT NULL,
    duration_ms      BIGINT       NOT NULL,
    outcome          VARCHAR(16)  NOT NULL,
    config_version   VARCHAR(64)  NOT NULL,
    correlation_id   VARCHAR(128) NULL,
    started_at       TIMESTAMPTZ  NOT NULL,
    finished_at      TIMESTAMPTZ  NOT NULL,
    CONSTRAINT fk_measurement_dispatch_attempt_task
        FOREIGN KEY (task_identity) REFERENCES measurement_task_identity (task_identity),
    CONSTRAINT fk_measurement_dispatch_attempt_config
        FOREIGN KEY (config_version) REFERENCES measurement_configuration_window (config_version),
    CONSTRAINT ck_measurement_dispatch_attempt_outcome
        CHECK (outcome IN ('COMPLETED', 'FAILED', 'REQUEUED')),
    CONSTRAINT ck_measurement_dispatch_attempt_attempt_no
        CHECK (attempt_no >= 1),
    CONSTRAINT ck_measurement_dispatch_attempt_duration
        CHECK (duration_ms >= 0),
    CONSTRAINT ck_measurement_dispatch_attempt_finish_order
        CHECK (finished_at >= started_at),
    CONSTRAINT uq_measurement_dispatch_attempt_task_attempt
        UNIQUE (task_identity, attempt_no)
);

CREATE INDEX IF NOT EXISTS ix_measurement_dispatch_attempt_task
    ON measurement_dispatch_attempt (task_identity);

CREATE INDEX IF NOT EXISTS ix_measurement_dispatch_attempt_correlation
    ON measurement_dispatch_attempt (correlation_id);

-- Calibration access path: only complete windows are queried, ordered by finish time.
CREATE INDEX IF NOT EXISTS ix_measurement_dispatch_attempt_config_window
    ON measurement_dispatch_attempt (config_version, finished_at);

-- Shadow A/B run: both arms share one correlation_id and the identical task_input_ref,
-- which is what makes the two outcomes comparable.
CREATE TABLE IF NOT EXISTS measurement_ab_run (
    correlation_id   VARCHAR(128) NOT NULL,
    task_input_ref   VARCHAR(256) NOT NULL,
    config_version   VARCHAR(64)  NOT NULL,
    opened_at        TIMESTAMPTZ  NOT NULL,
    closed_at        TIMESTAMPTZ  NULL,
    CONSTRAINT pk_measurement_ab_run PRIMARY KEY (correlation_id),
    CONSTRAINT fk_measurement_ab_run_config
        FOREIGN KEY (config_version) REFERENCES measurement_configuration_window (config_version),
    CONSTRAINT ck_measurement_ab_run_window_order
        CHECK (closed_at IS NULL OR closed_at >= opened_at)
);

CREATE INDEX IF NOT EXISTS ix_measurement_ab_run_task_input_ref
    ON measurement_ab_run (task_input_ref);

CREATE INDEX IF NOT EXISTS ix_measurement_ab_run_config_window
    ON measurement_ab_run (config_version, opened_at);

-- One row per arm of a Shadow A/B run. Terminal outcomes only.
CREATE TABLE IF NOT EXISTS measurement_ab_arm_outcome (
    id               BIGSERIAL    PRIMARY KEY,
    correlation_id   VARCHAR(128) NOT NULL,
    arm              VARCHAR(16)  NOT NULL,
    attempt_id       BIGINT       NOT NULL,
    worker_id        VARCHAR(128) NOT NULL,
    duration_ms      BIGINT       NOT NULL,
    outcome          VARCHAR(16)  NOT NULL,
    config_version   VARCHAR(64)  NOT NULL,
    recorded_at      TIMESTAMPTZ  NOT NULL DEFAULT now(),
    CONSTRAINT fk_measurement_ab_arm_outcome_run
        FOREIGN KEY (correlation_id) REFERENCES measurement_ab_run (correlation_id),
    CONSTRAINT fk_measurement_ab_arm_outcome_attempt
        FOREIGN KEY (attempt_id) REFERENCES measurement_dispatch_attempt (attempt_id),
    CONSTRAINT fk_measurement_ab_arm_outcome_config
        FOREIGN KEY (config_version) REFERENCES measurement_configuration_window (config_version),
    CONSTRAINT ck_measurement_ab_arm_outcome_arm
        CHECK (arm IN ('CONTROL', 'TREATMENT')),
    CONSTRAINT ck_measurement_ab_arm_outcome_outcome
        CHECK (outcome IN ('COMPLETED', 'FAILED')),
    CONSTRAINT ck_measurement_ab_arm_outcome_duration
        CHECK (duration_ms >= 0),
    CONSTRAINT uq_measurement_ab_arm_outcome_corr_arm
        UNIQUE (correlation_id, arm)
);

CREATE INDEX IF NOT EXISTS ix_measurement_ab_arm_outcome_attempt
    ON measurement_ab_arm_outcome (attempt_id);

CREATE INDEX IF NOT EXISTS ix_measurement_ab_arm_outcome_config_window
    ON measurement_ab_arm_outcome (config_version, recorded_at);
