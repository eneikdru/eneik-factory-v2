-- Measurement evidence schema: pool dispatch attempts and Shadow A/B arm outcomes.
-- Every record carries the configuration version in force so that scoring and
-- calibration operate on evidence rather than impressions.

CREATE TABLE IF NOT EXISTS dispatch_attempt (
    attempt_id        BIGSERIAL    PRIMARY KEY,
    task_identity     VARCHAR(128) NOT NULL,
    correlation_id    VARCHAR(128) NOT NULL,
    worker_id         VARCHAR(128) NOT NULL,
    config_version    VARCHAR(64)  NOT NULL,
    outcome           VARCHAR(32)  NOT NULL,
    duration_millis   BIGINT       NOT NULL,
    attempt_number    INTEGER      NOT NULL,
    recorded_at       TIMESTAMPTZ  NOT NULL DEFAULT now(),
    CONSTRAINT dispatch_attempt_outcome_chk
        CHECK (outcome IN ('SUCCEEDED', 'FAILED', 'CANCELLED')),
    CONSTRAINT dispatch_attempt_duration_chk
        CHECK (duration_millis >= 0),
    CONSTRAINT dispatch_attempt_number_chk
        CHECK (attempt_number >= 1)
);

CREATE INDEX IF NOT EXISTS idx_dispatch_attempt_task_identity
    ON dispatch_attempt (task_identity);

CREATE INDEX IF NOT EXISTS idx_dispatch_attempt_correlation
    ON dispatch_attempt (correlation_id);

CREATE INDEX IF NOT EXISTS idx_dispatch_attempt_config_version
    ON dispatch_attempt (config_version, recorded_at);

CREATE TABLE IF NOT EXISTS ab_arm_outcome (
    arm_outcome_id    BIGSERIAL    PRIMARY KEY,
    correlation_id    VARCHAR(128) NOT NULL,
    task_input_ref    VARCHAR(256) NOT NULL,
    arm               VARCHAR(16)  NOT NULL,
    worker_id         VARCHAR(128) NOT NULL,
    config_version    VARCHAR(64)  NOT NULL,
    outcome           VARCHAR(32)  NOT NULL,
    duration_millis   BIGINT       NOT NULL,
    recorded_at       TIMESTAMPTZ  NOT NULL DEFAULT now(),
    CONSTRAINT ab_arm_outcome_arm_chk
        CHECK (arm IN ('A', 'B')),
    CONSTRAINT ab_arm_outcome_outcome_chk
        CHECK (outcome IN ('SUCCEEDED', 'FAILED', 'CANCELLED')),
    CONSTRAINT ab_arm_outcome_duration_chk
        CHECK (duration_millis >= 0),
    CONSTRAINT ab_arm_outcome_unique_arm
        UNIQUE (correlation_id, arm)
);

CREATE INDEX IF NOT EXISTS idx_ab_arm_outcome_correlation
    ON ab_arm_outcome (correlation_id);

CREATE INDEX IF NOT EXISTS idx_ab_arm_outcome_config_version
    ON ab_arm_outcome (config_version, recorded_at);

-- A configuration window is complete once it has been explicitly closed.
-- Calibration queries must read only from closed windows.
CREATE TABLE IF NOT EXISTS config_window (
    config_version    VARCHAR(64)  PRIMARY KEY,
    opened_at         TIMESTAMPTZ  NOT NULL,
    closed_at         TIMESTAMPTZ  NULL,
    CONSTRAINT config_window_order_chk
        CHECK (closed_at IS NULL OR closed_at >= opened_at)
);

CREATE VIEW IF NOT EXISTS calibration_evidence AS
SELECT
    d.attempt_id,
    d.task_identity,
    d.correlation_id,
    d.worker_id,
    d.config_version,
    d.outcome,
    d.duration_millis,
    d.attempt_number,
    d.recorded_at
FROM dispatch_attempt d
JOIN config_window w
    ON w.config_version = d.config_version
WHERE w.closed_at IS NOT NULL
  AND d.recorded_at >= w.opened_at
  AND d.recorded_at <= w.closed_at;
