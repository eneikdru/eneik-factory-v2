-- Measurement storage for pool dispatch and A/B evidence.
-- Every dispatch attempt and every A/B arm outcome is stored together with the
-- configuration version that was in force, so scoring and calibration operate on
-- evidence rather than impressions.

CREATE TABLE pool_dispatch_attempt (
    id                    BIGSERIAL    PRIMARY KEY,
    task_identity         VARCHAR(128) NOT NULL,
    correlation_id        VARCHAR(128) NOT NULL,
    attempt_number        INTEGER      NOT NULL,
    worker_id             VARCHAR(128) NOT NULL,
    duration_ms           BIGINT       NOT NULL,
    outcome               VARCHAR(32)  NOT NULL,
    config_version        VARCHAR(64)  NOT NULL,
    config_window_start   TIMESTAMPTZ  NOT NULL,
    config_window_end     TIMESTAMPTZ  NOT NULL,
    task_input_ref        VARCHAR(256) NOT NULL,
    ab_run_id             VARCHAR(128),
    ab_arm                VARCHAR(16),
    created_at            TIMESTAMPTZ  NOT NULL DEFAULT now(),
    CONSTRAINT pool_dispatch_attempt_outcome_chk
        CHECK (outcome IN ('COMPLETED', 'FAILED', 'REQUEUED')),
    CONSTRAINT pool_dispatch_attempt_arm_chk
        CHECK (ab_arm IS NULL OR ab_arm IN ('CONTROL', 'TREATMENT')),
    CONSTRAINT pool_dispatch_attempt_attempt_number_chk
        CHECK (attempt_number >= 1),
    CONSTRAINT pool_dispatch_attempt_duration_chk
        CHECK (duration_ms >= 0),
    CONSTRAINT pool_dispatch_attempt_window_chk
        CHECK (config_window_end > config_window_start),
    CONSTRAINT pool_dispatch_attempt_identity_attempt_uq
        UNIQUE (task_identity, attempt_number)
);

-- A requeued task completing on another worker must be linked to one task identity.
CREATE INDEX pool_dispatch_attempt_task_identity_idx
    ON pool_dispatch_attempt (task_identity);

-- Calibration queries filter by a complete configuration window.
CREATE INDEX pool_dispatch_attempt_config_window_idx
    ON pool_dispatch_attempt (config_version, config_window_start, config_window_end);

-- Shadow A/B: both arms share one correlation id and one task input reference.
CREATE INDEX pool_dispatch_attempt_ab_run_idx
    ON pool_dispatch_attempt (ab_run_id, ab_arm)
    WHERE ab_run_id IS NOT NULL;

CREATE TABLE pool_ab_run (
    id                    BIGSERIAL    PRIMARY KEY,
    ab_run_id             VARCHAR(128) NOT NULL,
    correlation_id        VARCHAR(128) NOT NULL,
    task_input_ref        VARCHAR(256) NOT NULL,
    config_version        VARCHAR(64)  NOT NULL,
    config_window_start   TIMESTAMPTZ  NOT NULL,
    config_window_end     TIMESTAMPTZ  NOT NULL,
    control_outcome       VARCHAR(32),
    treatment_outcome     VARCHAR(32),
    created_at            TIMESTAMPTZ  NOT NULL DEFAULT now(),
    CONSTRAINT pool_ab_run_id_uq UNIQUE (ab_run_id),
    CONSTRAINT pool_ab_run_control_outcome_chk
        CHECK (control_outcome IS NULL OR control_outcome IN ('COMPLETED', 'FAILED', 'REQUEUED')),
    CONSTRAINT pool_ab_run_treatment_outcome_chk
        CHECK (treatment_outcome IS NULL OR treatment_outcome IN ('COMPLETED', 'FAILED', 'REQUEUED')),
    CONSTRAINT pool_ab_run_window_chk
        CHECK (config_window_end > config_window_start)
);

CREATE INDEX pool_ab_run_correlation_idx
    ON pool_ab_run (correlation_id);
