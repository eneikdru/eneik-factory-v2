-- Pool dispatch evidence store.
-- One row per dispatch attempt of a task to a worker, including Shadow A/B arms.
-- Supports: per-dispatch evidence (worker, duration, outcome, config version),
-- Shadow A/B pairing by correlation id, requeue linkage by task identity,
-- and calibration queries restricted to a complete configuration window.

CREATE TABLE pool_dispatch_evidence (
    id                  BIGSERIAL       PRIMARY KEY,

    -- Task identity: stable across requeues/retries of the same logical task.
    task_identity       VARCHAR(128)    NOT NULL,
    -- Monotonic attempt counter within task_identity (1-based).
    attempt_no          INTEGER         NOT NULL,

    -- Worker that executed this attempt.
    worker_id           VARCHAR(128)    NOT NULL,

    -- Outcome of the attempt.
    outcome             VARCHAR(32)     NOT NULL,

    -- Wall-clock duration of the attempt in milliseconds.
    duration_ms         BIGINT          NOT NULL,

    -- Configuration version in force for this attempt.
    config_version      VARCHAR(128)    NOT NULL,

    -- Shadow A/B pairing: both arms share one correlation id and one input ref.
    correlation_id      VARCHAR(128),
    arm                 VARCHAR(16),
    task_input_ref      VARCHAR(256),

    -- Configuration window bounds, used to restrict calibration to complete windows.
    config_window_start TIMESTAMPTZ     NOT NULL,
    config_window_end   TIMESTAMPTZ,

    recorded_at         TIMESTAMPTZ     NOT NULL DEFAULT now(),

    CONSTRAINT pool_dispatch_evidence_outcome_chk
        CHECK (outcome IN ('completed', 'failed', 'cancelled', 'timeout')),
    CONSTRAINT pool_dispatch_evidence_arm_chk
        CHECK (arm IS NULL OR arm IN ('control', 'treatment')),
    CONSTRAINT pool_dispatch_evidence_attempt_chk
        CHECK (attempt_no >= 1),
    CONSTRAINT pool_dispatch_evidence_duration_chk
        CHECK (duration_ms >= 0),
    CONSTRAINT pool_dispatch_evidence_window_chk
        CHECK (config_window_end IS NULL OR config_window_end >= config_window_start),
    -- A Shadow A/B row must carry both pairing keys together.
    CONSTRAINT pool_dispatch_evidence_ab_pair_chk
        CHECK ((correlation_id IS NULL) = (arm IS NULL)),
    -- One attempt number per task identity, and one arm per correlation id.
    CONSTRAINT pool_dispatch_evidence_task_attempt_uq
        UNIQUE (task_identity, attempt_no),
    CONSTRAINT pool_dispatch_evidence_correlation_arm_uq
        UNIQUE (correlation_id, arm)
);

-- Requeue linkage: all attempts of one task identity, in order.
CREATE INDEX pool_dispatch_evidence_task_identity_idx
    ON pool_dispatch_evidence (task_identity, attempt_no);

-- Calibration queries: complete configuration windows only.
CREATE INDEX pool_dispatch_evidence_config_window_idx
    ON pool_dispatch_evidence (config_version, config_window_start, config_window_end);

-- Shadow A/B lookups by correlation id.
CREATE INDEX pool_dispatch_evidence_correlation_idx
    ON pool_dispatch_evidence (correlation_id)
    WHERE correlation_id IS NOT NULL;

-- Worker quality aggregation.
CREATE INDEX pool_dispatch_evidence_worker_idx
    ON pool_dispatch_evidence (worker_id, recorded_at);
