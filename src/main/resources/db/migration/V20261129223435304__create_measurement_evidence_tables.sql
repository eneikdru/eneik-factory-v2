-- Measurement evidence baseline: pool dispatch attempts and Shadow A/B arm outcomes.
-- Every record carries the configuration version in force so scoring and
-- calibration operate on evidence rather than impressions.

CREATE TABLE IF NOT EXISTS dispatch_attempt (
    id                  BIGSERIAL PRIMARY KEY,
    task_identity       VARCHAR(128) NOT NULL,
    correlation_id      VARCHAR(128) NOT NULL,
    task_input_ref      VARCHAR(256) NOT NULL,
    worker_id           VARCHAR(128) NOT NULL,
    attempt_number      INTEGER      NOT NULL CHECK (attempt_number >= 1),
    outcome             VARCHAR(32)  NOT NULL CHECK (outcome IN ('SUCCEEDED', 'FAILED', 'REQUEUED')),
    duration_millis     BIGINT       NOT NULL CHECK (duration_millis >= 0),
    config_version      VARCHAR(64)  NOT NULL,
    config_window_open  BOOLEAN      NOT NULL DEFAULT TRUE,
    recorded_at         TIMESTAMPTZ  NOT NULL DEFAULT now(),
    CONSTRAINT uq_dispatch_attempt_identity_number UNIQUE (task_identity, attempt_number)
);

CREATE INDEX IF NOT EXISTS idx_dispatch_attempt_task_identity
    ON dispatch_attempt (task_identity);
CREATE INDEX IF NOT EXISTS idx_dispatch_attempt_correlation
    ON dispatch_attempt (correlation_id);
CREATE INDEX IF NOT EXISTS idx_dispatch_attempt_config_version
    ON dispatch_attempt (config_version);

CREATE TABLE IF NOT EXISTS ab_arm_outcome (
    id                  BIGSERIAL PRIMARY KEY,
    correlation_id      VARCHAR(128) NOT NULL,
    task_input_ref      VARCHAR(256) NOT NULL,
    arm                 VARCHAR(16)  NOT NULL CHECK (arm IN ('A', 'B')),
    worker_id           VARCHAR(128) NOT NULL,
    outcome             VARCHAR(32)  NOT NULL CHECK (outcome IN ('SUCCEEDED', 'FAILED')),
    duration_millis     BIGINT       NOT NULL CHECK (duration_millis >= 0),
    config_version      VARCHAR(64)  NOT NULL,
    config_window_open  BOOLEAN      NOT NULL DEFAULT TRUE,
    recorded_at         TIMESTAMPTZ  NOT NULL DEFAULT now(),
    CONSTRAINT uq_ab_arm_outcome_correlation_arm UNIQUE (correlation_id, arm)
);

CREATE INDEX IF NOT EXISTS idx_ab_arm_outcome_correlation
    ON ab_arm_outcome (correlation_id);
CREATE INDEX IF NOT EXISTS idx_ab_arm_outcome_config_version
    ON ab_arm_outcome (config_version);

-- Calibration read model: only records belonging to a complete configuration
-- window are exposed. A window is complete when every row sharing the same
-- config_version is still marked open (no partial/aborted window).
CREATE OR REPLACE VIEW calibration_evidence AS
SELECT
    'DISPATCH' AS evidence_kind,
    d.id,
    d.task_identity,
    d.correlation_id,
    d.task_input_ref,
    d.worker_id,
    d.outcome,
    d.duration_millis,
    d.config_version,
    d.recorded_at
FROM dispatch_attempt d
WHERE d.config_window_open = TRUE
  AND NOT EXISTS (
      SELECT 1 FROM dispatch_attempt x
      WHERE x.config_version = d.config_version
        AND x.config_window_open = FALSE
  )
UNION ALL
SELECT
    'AB_ARM' AS evidence_kind,
    a.id,
    NULL::VARCHAR(128) AS task_identity,
    a.correlation_id,
    a.task_input_ref,
    a.worker_id,
    a.outcome,
    a.duration_millis,
    a.config_version,
    a.recorded_at
FROM ab_arm_outcome a
WHERE a.config_window_open = TRUE
  AND NOT EXISTS (
      SELECT 1 FROM ab_arm_outcome y
      WHERE y.config_version = a.config_version
        AND y.config_window_open = FALSE
  );
