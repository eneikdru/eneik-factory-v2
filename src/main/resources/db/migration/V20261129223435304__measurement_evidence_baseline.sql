-- Measurement evidence baseline: pool dispatch attempts and Shadow A/B arm outcomes.
-- Every record carries the configuration version in force so scoring and
-- calibration operate on evidence rather than impressions.

CREATE TABLE dispatch_attempt (
    id                  BIGSERIAL    PRIMARY KEY,
    task_id             VARCHAR(128) NOT NULL,
    attempt_no          INTEGER      NOT NULL,
    worker_id           VARCHAR(128) NOT NULL,
    outcome             VARCHAR(16)  NOT NULL,
    duration_ms         BIGINT       NOT NULL,
    config_version      VARCHAR(64)  NOT NULL,
    config_window_id    VARCHAR(64)  NOT NULL,
    started_at          TIMESTAMPTZ  NOT NULL,
    finished_at         TIMESTAMPTZ  NOT NULL,
    CONSTRAINT uq_dispatch_attempt_task_attempt UNIQUE (task_id, attempt_no),
    CONSTRAINT ck_dispatch_attempt_outcome
        CHECK (outcome IN ('completed', 'failed', 'cancelled')),
    CONSTRAINT ck_dispatch_attempt_duration
        CHECK (duration_ms >= 0),
    CONSTRAINT ck_dispatch_attempt_attempt_no
        CHECK (attempt_no >= 1),
    CONSTRAINT ck_dispatch_attempt_time_order
        CHECK (finished_at >= started_at)
);

CREATE INDEX ix_dispatch_attempt_task_id ON dispatch_attempt (task_id);
CREATE INDEX ix_dispatch_attempt_config_window ON dispatch_attempt (config_window_id);

CREATE TABLE ab_run_arm (
    id                  BIGSERIAL    PRIMARY KEY,
    correlation_id      VARCHAR(128) NOT NULL,
    arm                 VARCHAR(16)  NOT NULL,
    task_input_ref      VARCHAR(256) NOT NULL,
    worker_id           VARCHAR(128) NOT NULL,
    outcome             VARCHAR(16)  NOT NULL,
    duration_ms         BIGINT       NOT NULL,
    config_version      VARCHAR(64)  NOT NULL,
    config_window_id    VARCHAR(64)  NOT NULL,
    recorded_at         TIMESTAMPTZ  NOT NULL,
    CONSTRAINT uq_ab_run_arm_correlation_arm UNIQUE (correlation_id, arm),
    CONSTRAINT ck_ab_run_arm_arm
        CHECK (arm IN ('control', 'treatment')),
    CONSTRAINT ck_ab_run_arm_outcome
        CHECK (outcome IN ('completed', 'failed', 'cancelled')),
    CONSTRAINT ck_ab_run_arm_duration
        CHECK (duration_ms >= 0)
);

CREATE INDEX ix_ab_run_arm_correlation_id ON ab_run_arm (correlation_id);
CREATE INDEX ix_ab_run_arm_config_window ON ab_run_arm (config_window_id);

-- A configuration window is complete only once it has been explicitly closed.
CREATE TABLE config_window (
    config_window_id    VARCHAR(64)  PRIMARY KEY,
    config_version      VARCHAR(64)  NOT NULL,
    opened_at           TIMESTAMPTZ  NOT NULL,
    closed_at           TIMESTAMPTZ  NULL,
    CONSTRAINT ck_config_window_closed_after_opened
        CHECK (closed_at IS NULL OR closed_at >= opened_at)
);

-- Calibration reads only evidence from complete (closed) configuration windows.
CREATE VIEW calibration_evidence AS
SELECT
    'dispatch'::text      AS evidence_kind,
    d.task_id             AS subject_ref,
    d.worker_id           AS worker_id,
    d.outcome             AS outcome,
    d.duration_ms         AS duration_ms,
    d.config_version      AS config_version,
    d.config_window_id    AS config_window_id
FROM dispatch_attempt d
JOIN config_window w ON w.config_window_id = d.config_window_id
WHERE w.closed_at IS NOT NULL
UNION ALL
SELECT
    'ab_arm'::text        AS evidence_kind,
    a.correlation_id      AS subject_ref,
    a.worker_id           AS worker_id,
    a.outcome             AS outcome,
    a.duration_ms         AS duration_ms,
    a.config_version      AS config_version,
    a.config_window_id    AS config_window_id
FROM ab_run_arm a
JOIN config_window w ON w.config_window_id = a.config_window_id
WHERE w.closed_at IS NOT NULL;
