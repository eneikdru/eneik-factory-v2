-- Measurement evidence baseline: pool dispatch telemetry and Shadow A/B outcomes.
-- BARCAN-TAG-08: every dispatch attempt and A/B arm outcome is stored together
-- with the configuration version in force, so scoring and weight calibration
-- operate on recorded evidence rather than impressions.
--
-- Normalized to 3NF: configuration identity, task identity and attempt evidence
-- are separate relations. Additive-only; no destructive statements.
-- Table names use the measurement_* namespace so this migration never
-- re-creates a table already defined by a sibling migration.

-- A configuration version in force over a bounded window. Calibration may only
-- consume evidence from windows where is_complete = TRUE.
CREATE TABLE measurement_configuration_window (
    config_version    VARCHAR(64)  NOT NULL,
    window_started_at TIMESTAMPTZ  NOT NULL,
    window_closed_at  TIMESTAMPTZ  NULL,
    is_complete       BOOLEAN      NOT NULL DEFAULT FALSE,
    created_at        TIMESTAMPTZ  NOT NULL DEFAULT now(),
    CONSTRAINT pk_measurement_configuration_window
        PRIMARY KEY (config_version),
    CONSTRAINT ck_measurement_configuration_window_complete
        CHECK (
            (is_complete = FALSE AND window_closed_at IS NULL)
            OR (is_complete = TRUE AND window_closed_at IS NOT NULL
                AND window_closed_at >= window_started_at)
        )
);

-- Stable identity for a unit of dispatched work. A requeue after worker
-- failure reuses the same task_identity so all attempts stay linked.
CREATE TABLE measurement_task_identity (
    task_identity  VARCHAR(128) NOT NULL,
    task_input_ref VARCHAR(256) NOT NULL,
    created_at     TIMESTAMPTZ  NOT NULL DEFAULT now(),
    CONSTRAINT pk_measurement_task_identity
        PRIMARY KEY (task_identity)
);

-- One row per worker attempt at a task.
CREATE TABLE measurement_dispatch_attempt (
    attempt_id       BIGSERIAL    PRIMARY KEY,
    task_identity    VARCHAR(128) NOT NULL,
    attempt_no       INTEGER      NOT NULL,
    worker_id        VARCHAR(128) NOT NULL,
    duration_ms      BIGINT       NOT NULL,
    outcome          VARCHAR(16)  NOT NULL,
    config_version   VARCHAR(64)  NOT NULL,
    correlation_id   VARCHAR(128) NULL,
    started_at       TIMESTAMPTZ  NOT NULL,
    finished_at      TIMESTAMPTZ  NULL,
    recorded_at      TIMESTAMPTZ  NOT NULL DEFAULT now(),
    CONSTRAINT fk_measurement_dispatch_attempt_task
        FOREIGN KEY (task_identity)
        REFERENCES measurement_task_identity (task_identity),
    CONSTRAINT fk_measurement_dispatch_attempt_config
        FOREIGN KEY (config_version)
        REFERENCES measurement_configuration_window (config_version),
    CONSTRAINT uq_measurement_dispatch_attempt_task_no
        UNIQUE (task_identity, attempt_no),
    CONSTRAINT ck_measurement_dispatch_attempt_no
        CHECK (attempt_no >= 1),
    CONSTRAINT ck_measurement_dispatch_attempt_duration
        CHECK (duration_ms >= 0),
    CONSTRAINT ck_measurement_dispatch_attempt_outcome
        CHECK (outcome IN ('COMPLETED', 'FAILED', 'REQUEUED', 'CANCELLED')),
    CONSTRAINT ck_measurement_dispatch_attempt_finish_order
        CHECK (finished_at IS NULL OR finished_at >= started_at)
);

CREATE INDEX ix_measurement_dispatch_attempt_task
    ON measurement_dispatch_attempt (task_identity);

CREATE INDEX ix_measurement_dispatch_attempt_correlation
    ON measurement_dispatch_attempt (correlation_id);

CREATE INDEX ix_measurement_dispatch_attempt_config_recorded
    ON measurement_dispatch_attempt (config_version, recorded_at);

-- One Shadow A/B run. Both arms of a run share the correlation id and the
-- identical task input reference, so the arms are always comparable.
CREATE TABLE measurement_ab_run (
    correlation_id  VARCHAR(128) NOT NULL,
    task_input_ref  VARCHAR(256) NOT NULL,
    config_version  VARCHAR(64)  NOT NULL,
    opened_at       TIMESTAMPTZ  NOT NULL,
    closed_at       TIMESTAMPTZ  NULL,
    CONSTRAINT pk_measurement_ab_run
        PRIMARY KEY (correlation_id),
    CONSTRAINT fk_measurement_ab_run_config
        FOREIGN KEY (config_version)
        REFERENCES measurement_configuration_window (config_version),
    CONSTRAINT ck_measurement_ab_run_window_order
        CHECK (closed_at IS NULL OR closed_at >= opened_at)
);

CREATE INDEX ix_measurement_ab_run_task_input_ref
    ON measurement_ab_run (task_input_ref);

CREATE INDEX ix_measurement_ab_run_config
    ON measurement_ab_run (config_version);

-- One row per arm outcome of a Shadow A/B run.
CREATE TABLE measurement_ab_arm_outcome (
    outcome_id      BIGSERIAL    PRIMARY KEY,
    correlation_id  VARCHAR(128) NOT NULL,
    arm             VARCHAR(16)  NOT NULL,
    worker_id       VARCHAR(128) NOT NULL,
    duration_ms     BIGINT       NOT NULL,
    outcome         VARCHAR(16)  NOT NULL,
    config_version  VARCHAR(64)  NOT NULL,
    recorded_at     TIMESTAMPTZ  NOT NULL DEFAULT now(),
    CONSTRAINT fk_measurement_ab_arm_outcome_run
        FOREIGN KEY (correlation_id)
        REFERENCES measurement_ab_run (correlation_id),
    CONSTRAINT fk_measurement_ab_arm_outcome_config
        FOREIGN KEY (config_version)
        REFERENCES measurement_configuration_window (config_version),
    CONSTRAINT uq_measurement_ab_arm_outcome_corr_arm
        UNIQUE (correlation_id, arm),
    CONSTRAINT ck_measurement_ab_arm_outcome_arm
        CHECK (arm IN ('CONTROL', 'TREATMENT')),
    CONSTRAINT ck_measurement_ab_arm_outcome_outcome
        CHECK (outcome IN ('COMPLETED', 'FAILED', 'REQUEUED', 'CANCELLED')),
    CONSTRAINT ck_measurement_ab_arm_outcome_duration
        CHECK (duration_ms >= 0)
);

CREATE INDEX ix_measurement_ab_arm_outcome_config
    ON measurement_ab_arm_outcome (config_version);

CREATE INDEX ix_measurement_ab_arm_outcome_correlation
    ON measurement_ab_arm_outcome (correlation_id);
