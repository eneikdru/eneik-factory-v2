-- Measurement evidence schema: pool dispatch and A/B outcome storage.
-- Every dispatch and every A/B arm outcome is stored together with the
-- configuration version in force, so scoring and calibration operate on
-- evidence rather than impressions.

CREATE TABLE IF NOT EXISTS configuration_window (
    configuration_version VARCHAR(64) PRIMARY KEY,
    opened_at             TIMESTAMP WITH TIME ZONE NOT NULL,
    closed_at             TIMESTAMP WITH TIME ZONE,
    is_complete           BOOLEAN NOT NULL DEFAULT FALSE,
    CONSTRAINT configuration_window_closed_after_opened
        CHECK (closed_at IS NULL OR closed_at >= opened_at)
);

CREATE TABLE IF NOT EXISTS task_identity (
    task_id        VARCHAR(64) PRIMARY KEY,
    task_input_ref VARCHAR(128) NOT NULL,
    created_at     TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE IF NOT EXISTS pool_dispatch_evidence (
    dispatch_id           VARCHAR(64) PRIMARY KEY,
    task_id               VARCHAR(64) NOT NULL,
    worker_id             VARCHAR(64) NOT NULL,
    attempt_number        INTEGER NOT NULL,
    outcome               VARCHAR(16) NOT NULL,
    duration_millis       BIGINT NOT NULL,
    configuration_version VARCHAR(64) NOT NULL,
    recorded_at           TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT pool_dispatch_evidence_task_fk
        FOREIGN KEY (task_id) REFERENCES task_identity (task_id),
    CONSTRAINT pool_dispatch_evidence_config_fk
        FOREIGN KEY (configuration_version) REFERENCES configuration_window (configuration_version),
    CONSTRAINT pool_dispatch_evidence_outcome_ck
        CHECK (outcome IN ('SUCCESS', 'FAILURE', 'TIMEOUT', 'CANCELLED')),
    CONSTRAINT pool_dispatch_evidence_duration_ck
        CHECK (duration_millis >= 0),
    CONSTRAINT pool_dispatch_evidence_attempt_ck
        CHECK (attempt_number >= 1)
);

CREATE INDEX IF NOT EXISTS idx_pool_dispatch_evidence_task
    ON pool_dispatch_evidence (task_id, attempt_number);

CREATE INDEX IF NOT EXISTS idx_pool_dispatch_evidence_config
    ON pool_dispatch_evidence (configuration_version, recorded_at);

CREATE TABLE IF NOT EXISTS ab_run_evidence (
    ab_evidence_id        VARCHAR(64) PRIMARY KEY,
    correlation_id        VARCHAR(64) NOT NULL,
    arm                   VARCHAR(16) NOT NULL,
    task_input_ref        VARCHAR(128) NOT NULL,
    worker_id             VARCHAR(64) NOT NULL,
    outcome               VARCHAR(16) NOT NULL,
    duration_millis       BIGINT NOT NULL,
    configuration_version VARCHAR(64) NOT NULL,
    recorded_at           TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT ab_run_evidence_config_fk
        FOREIGN KEY (configuration_version) REFERENCES configuration_window (configuration_version),
    CONSTRAINT ab_run_evidence_arm_ck
        CHECK (arm IN ('A', 'B')),
    CONSTRAINT ab_run_evidence_outcome_ck
        CHECK (outcome IN ('SUCCESS', 'FAILURE', 'TIMEOUT', 'CANCELLED')),
    CONSTRAINT ab_run_evidence_duration_ck
        CHECK (duration_millis >= 0),
    CONSTRAINT ab_run_evidence_arm_unique
        UNIQUE (correlation_id, arm)
);

CREATE INDEX IF NOT EXISTS idx_ab_run_evidence_correlation
    ON ab_run_evidence (correlation_id);

CREATE INDEX IF NOT EXISTS idx_ab_run_evidence_config
    ON ab_run_evidence (configuration_version, recorded_at);
