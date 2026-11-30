-- Measurement evidence schema (BARCAN-TAG-08)
-- Reserved Flyway version V20261129223435304.
-- Stores pool dispatch attempts and Shadow A/B arm outcomes so that scoring and
-- calibration operate on evidence rather than impressions.

CREATE TABLE IF NOT EXISTS dispatch_attempt (
    id              BIGSERIAL PRIMARY KEY,
    task_identity   VARCHAR(128) NOT NULL,
    worker_id       VARCHAR(128) NOT NULL,
    duration_ms     BIGINT       NOT NULL,
    outcome         VARCHAR(32)  NOT NULL,
    config_version  VARCHAR(64)  NOT NULL,
    recorded_at     TIMESTAMPTZ  NOT NULL DEFAULT now()
);

CREATE INDEX IF NOT EXISTS idx_dispatch_attempt_task_identity
    ON dispatch_attempt (task_identity);

CREATE INDEX IF NOT EXISTS idx_dispatch_attempt_config_version
    ON dispatch_attempt (config_version, recorded_at);

CREATE TABLE IF NOT EXISTS ab_arm_outcome (
    id              BIGSERIAL PRIMARY KEY,
    correlation_id  VARCHAR(128) NOT NULL,
    arm             VARCHAR(16)  NOT NULL,
    task_input_ref  VARCHAR(256) NOT NULL,
    outcome         VARCHAR(32)  NOT NULL,
    config_version  VARCHAR(64)  NOT NULL,
    recorded_at     TIMESTAMPTZ  NOT NULL DEFAULT now()
);

CREATE INDEX IF NOT EXISTS idx_ab_arm_outcome_correlation_id
    ON ab_arm_outcome (correlation_id);

CREATE INDEX IF NOT EXISTS idx_ab_arm_outcome_config_version
    ON ab_arm_outcome (config_version, recorded_at);
