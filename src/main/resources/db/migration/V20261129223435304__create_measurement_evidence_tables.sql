-- Measurement evidence schema: pool dispatch attempts and Shadow A/B outcomes.
-- Version reserved by the orchestrator; do not renumber.

CREATE TABLE dispatch_attempt (
    id                  BIGSERIAL PRIMARY KEY,
    task_identity       VARCHAR(128) NOT NULL,
    attempt_no          INTEGER      NOT NULL,
    worker_id           VARCHAR(128) NOT NULL,
    duration_ms         BIGINT       NOT NULL,
    outcome             VARCHAR(32)  NOT NULL,
    config_version      VARCHAR(64)  NOT NULL,
    correlation_id      VARCHAR(128),
    task_input_ref      VARCHAR(256) NOT NULL,
    started_at          TIMESTAMPTZ  NOT NULL,
    finished_at         TIMESTAMPTZ  NOT NULL,
    CONSTRAINT dispatch_attempt_outcome_chk
        CHECK (outcome IN ('COMPLETED', 'FAILED', 'REQUEUED', 'CANCELLED')),
    CONSTRAINT dispatch_attempt_duration_chk
        CHECK (duration_ms >= 0),
    CONSTRAINT dispatch_attempt_attempt_no_chk
        CHECK (attempt_no >= 1),
    CONSTRAINT dispatch_attempt_window_chk
        CHECK (finished_at >= started_at),
    CONSTRAINT dispatch_attempt_identity_attempt_uq
        UNIQUE (task_identity, attempt_no)
);

CREATE INDEX dispatch_attempt_task_identity_idx
    ON dispatch_attempt (task_identity);

CREATE INDEX dispatch_attempt_config_version_idx
    ON dispatch_attempt (config_version);

CREATE INDEX dispatch_attempt_correlation_idx
    ON dispatch_attempt (correlation_id)
    WHERE correlation_id IS NOT NULL;

CREATE TABLE ab_run (
    id                  BIGSERIAL PRIMARY KEY,
    correlation_id      VARCHAR(128) NOT NULL,
    arm                 VARCHAR(16)  NOT NULL,
    task_input_ref      VARCHAR(256) NOT NULL,
    worker_id           VARCHAR(128) NOT NULL,
    duration_ms         BIGINT       NOT NULL,
    outcome             VARCHAR(32)  NOT NULL,
    config_version      VARCHAR(64)  NOT NULL,
    started_at          TIMESTAMPTZ  NOT NULL,
    finished_at         TIMESTAMPTZ  NOT NULL,
    CONSTRAINT ab_run_arm_chk
        CHECK (arm IN ('CONTROL', 'TREATMENT')),
    CONSTRAINT ab_run_outcome_chk
        CHECK (outcome IN ('COMPLETED', 'FAILED', 'REQUEUED', 'CANCELLED')),
    CONSTRAINT ab_run_duration_chk
        CHECK (duration_ms >= 0),
    CONSTRAINT ab_run_window_chk
        CHECK (finished_at >= started_at),
    CONSTRAINT ab_run_correlation_arm_uq
        UNIQUE (correlation_id, arm)
);

CREATE INDEX ab_run_correlation_idx
    ON ab_run (correlation_id);

CREATE INDEX ab_run_config_version_idx
    ON ab_run (config_version);

-- A configuration window is complete when every configuration version that was
-- active during the window has at least one closed record and no record in the
-- window is still open. Calibration must read only complete windows.
CREATE VIEW calibration_complete_window AS
SELECT
    config_version,
    MIN(started_at)  AS window_start,
    MAX(finished_at) AS window_end,
    COUNT(*)         AS record_count
FROM (
    SELECT config_version, started_at, finished_at
    FROM dispatch_attempt
    UNION ALL
    SELECT config_version, started_at, finished_at
    FROM ab_run
) AS evidence
GROUP BY config_version
HAVING COUNT(*) FILTER (WHERE finished_at IS NULL) = 0
   AND COUNT(*) > 0;
