-- Evidence baseline: pool dispatch telemetry and Shadow A/B run outcomes.
-- Role: BARCAN-TAG-08 (Data Engineer / DBA)
--
-- Design notes:
--   * 3NF: configuration windows, task identity, dispatch attempts and A/B arms are
--     separate relations; no derived/duplicated columns.
--   * Lineage (foundherentism): every dispatch row carries the configuration
--     version in force at dispatch time, so calibration can only reason over
--     evidence whose provenance is recorded.
--   * Coherence: FK + CHECK constraints make partial or contradictory rows
--     unrepresentable rather than merely discouraged.
--   * Idempotency: natural keys (correlation_id, attempt_no) are UNIQUE, so a
--     retried writer cannot duplicate evidence.

-- ---------------------------------------------------------------------------
-- Configuration windows: the versioned configuration in force over a time range.
-- A window is 'complete' once closed_at is set; calibration queries only read
-- records whose dispatch timestamp falls inside a complete window.
-- ---------------------------------------------------------------------------
CREATE TABLE evidence_config_window (
    config_version   VARCHAR(64)  NOT NULL,
    opened_at        TIMESTAMPTZ  NOT NULL,
    closed_at        TIMESTAMPTZ  NULL,
    description      TEXT         NULL,
    CONSTRAINT pk_evidence_config_window PRIMARY KEY (config_version),
    CONSTRAINT ck_evidence_config_window_range
        CHECK (closed_at IS NULL OR closed_at > opened_at)
);

-- ---------------------------------------------------------------------------
-- Task identity: one row per logical task, stable across requeues and workers.
-- ---------------------------------------------------------------------------
CREATE TABLE evidence_task_identity (
    task_id          VARCHAR(64)  NOT NULL,
    created_at       TIMESTAMPTZ  NOT NULL,
    input_ref        VARCHAR(128) NOT NULL,
    CONSTRAINT pk_evidence_task_identity PRIMARY KEY (task_id)
);

-- ---------------------------------------------------------------------------
-- Dispatch attempts: one row per worker execution of a task.
-- attempt_no is monotonic per task_id, so a requeued task links all attempts
-- to a single task identity.
-- ---------------------------------------------------------------------------
CREATE TABLE evidence_dispatch_attempt (
    attempt_id       BIGSERIAL    NOT NULL,
    task_id          VARCHAR(64)  NOT NULL,
    attempt_no       INTEGER      NOT NULL,
    worker_id        VARCHAR(64)  NOT NULL,
    config_version   VARCHAR(64)  NOT NULL,
    started_at       TIMESTAMPTZ  NOT NULL,
    finished_at      TIMESTAMPTZ  NULL,
    duration_ms      BIGINT       NULL,
    outcome          VARCHAR(16)  NOT NULL,
    CONSTRAINT pk_evidence_dispatch_attempt PRIMARY KEY (attempt_id),
    CONSTRAINT uq_evidence_dispatch_attempt_task_no UNIQUE (task_id, attempt_no),
    CONSTRAINT fk_evidence_dispatch_attempt_task
        FOREIGN KEY (task_id) REFERENCES evidence_task_identity (task_id),
    CONSTRAINT fk_evidence_dispatch_attempt_config
        FOREIGN KEY (config_version) REFERENCES evidence_config_window (config_version),
    CONSTRAINT ck_evidence_dispatch_attempt_outcome
        CHECK (outcome IN ('completed', 'failed', 'cancelled')),
    CONSTRAINT ck_evidence_dispatch_attempt_attempt_no
        CHECK (attempt_no >= 1),
    CONSTRAINT ck_evidence_dispatch_attempt_duration
        CHECK (duration_ms IS NULL OR duration_ms >= 0),
    CONSTRAINT ck_evidence_dispatch_attempt_finish
        CHECK ((outcome = 'completed' AND finished_at IS NOT NULL AND duration_ms IS NOT NULL)
            OR (outcome <> 'completed'))
);

CREATE INDEX ix_evidence_dispatch_attempt_task
    ON evidence_dispatch_attempt (task_id, attempt_no);
CREATE INDEX ix_evidence_dispatch_attempt_config_started
    ON evidence_dispatch_attempt (config_version, started_at);

-- ---------------------------------------------------------------------------
-- Shadow A/B runs: both arms share one correlation_id and one input_ref.
-- ---------------------------------------------------------------------------
CREATE TABLE evidence_ab_run (
    correlation_id   VARCHAR(64)  NOT NULL,
    task_id          VARCHAR(64)  NOT NULL,
    input_ref        VARCHAR(128) NOT NULL,
    config_version   VARCHAR(64)  NOT NULL,
    created_at       TIMESTAMPTZ  NOT NULL,
    CONSTRAINT pk_evidence_ab_run PRIMARY KEY (correlation_id),
    CONSTRAINT fk_evidence_ab_run_task
        FOREIGN KEY (task_id) REFERENCES evidence_task_identity (task_id),
    CONSTRAINT fk_evidence_ab_run_config
        FOREIGN KEY (config_version) REFERENCES evidence_config_window (config_version)
);

CREATE TABLE evidence_ab_arm (
    correlation_id   VARCHAR(64)  NOT NULL,
    arm              VARCHAR(8)   NOT NULL,
    attempt_id       BIGINT       NOT NULL,
    outcome          VARCHAR(16)  NOT NULL,
    score            NUMERIC(12, 6) NULL,
    CONSTRAINT pk_evidence_ab_arm PRIMARY KEY (correlation_id, arm),
    CONSTRAINT fk_evidence_ab_arm_run
        FOREIGN KEY (correlation_id) REFERENCES evidence_ab_run (correlation_id),
    CONSTRAINT fk_evidence_ab_arm_attempt
        FOREIGN KEY (attempt_id) REFERENCES evidence_dispatch_attempt (attempt_id),
    CONSTRAINT ck_evidence_ab_arm_arm
        CHECK (arm IN ('control', 'treatment')),
    CONSTRAINT ck_evidence_ab_arm_outcome
        CHECK (outcome IN ('completed', 'failed', 'cancelled'))
);

CREATE INDEX ix_evidence_ab_arm_attempt
    ON evidence_ab_arm (attempt_id);

-- ---------------------------------------------------------------------------
-- Calibration view: only evidence from complete configuration windows.
-- A window is complete when closed_at is set; dispatch rows are attributed to
-- the window whose [opened_at, closed_at) range contains their started_at.
-- ---------------------------------------------------------------------------
CREATE VIEW evidence_calibration_dispatch AS
SELECT
    d.attempt_id,
    d.task_id,
    d.attempt_no,
    d.worker_id,
    d.config_version,
    d.started_at,
    d.finished_at,
    d.duration_ms,
    d.outcome
FROM evidence_dispatch_attempt d
JOIN evidence_config_window w
  ON w.config_version = d.config_version
WHERE w.closed_at IS NOT NULL
  AND d.started_at >= w.opened_at
  AND d.started_at <  w.closed_at;
