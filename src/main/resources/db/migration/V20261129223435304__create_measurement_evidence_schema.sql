-- Measurement evidence schema: pool dispatch attempts and Shadow A/B arm outcomes.
-- Reserved Flyway version V20261129223435304 (orchestrator-assigned, unique by construction).
--
-- Stores the evidence baseline required for scoring and calibration:
--   * every pool dispatch attempt (worker id, duration, outcome, configuration version)
--   * every Shadow A/B arm outcome under a shared correlation id and identical task input reference
--   * requeued attempts linked to one task identity
--   * calibration queries restricted to complete configuration windows

CREATE TABLE IF NOT EXISTS measurement_configuration_window (
    configuration_version VARCHAR(64) PRIMARY KEY,
    opened_at             TIMESTAMP WITH TIME ZONE NOT NULL,
    closed_at             TIMESTAMP WITH TIME ZONE,
    complete              BOOLEAN NOT NULL DEFAULT FALSE,
    CONSTRAINT chk_config_window_complete CHECK (
        (complete = FALSE) OR (closed_at IS NOT NULL AND closed_at >= opened_at)
    )
);

CREATE TABLE IF NOT EXISTS measurement_task_identity (
    task_identity_id VARCHAR(64) PRIMARY KEY,
    created_at       TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE IF NOT EXISTS pool_dispatch_attempt (
    attempt_id             VARCHAR(64) PRIMARY KEY,
    task_identity_id       VARCHAR(64) NOT NULL,
    attempt_ordinal        INTEGER NOT NULL,
    worker_id              VARCHAR(128) NOT NULL,
    duration_millis        BIGINT NOT NULL,
    outcome                VARCHAR(32) NOT NULL,
    configuration_version  VARCHAR(64) NOT NULL,
    dispatched_at          TIMESTAMP WITH TIME ZONE NOT NULL,
    completed_at           TIMESTAMP WITH TIME ZONE,
    CONSTRAINT fk_dispatch_task_identity
        FOREIGN KEY (task_identity_id) REFERENCES measurement_task_identity (task_identity_id),
    CONSTRAINT fk_dispatch_configuration
        FOREIGN KEY (configuration_version) REFERENCES measurement_configuration_window (configuration_version),
    CONSTRAINT uq_dispatch_task_ordinal UNIQUE (task_identity_id, attempt_ordinal),
    CONSTRAINT chk_dispatch_duration CHECK (duration_millis >= 0),
    CONSTRAINT chk_dispatch_outcome CHECK (outcome IN ('COMPLETED', 'FAILED', 'REQUEUED', 'CANCELLED')),
    CONSTRAINT chk_dispatch_completion CHECK (
        (outcome = 'COMPLETED' AND completed_at IS NOT NULL)
        OR (outcome <> 'COMPLETED')
    )
);

CREATE INDEX IF NOT EXISTS idx_dispatch_task_identity
    ON pool_dispatch_attempt (task_identity_id);

CREATE INDEX IF NOT EXISTS idx_dispatch_configuration
    ON pool_dispatch_attempt (configuration_version);

CREATE TABLE IF NOT EXISTS ab_arm_outcome (
    arm_outcome_id         VARCHAR(64) PRIMARY KEY,
    correlation_id         VARCHAR(64) NOT NULL,
    arm                    VARCHAR(16) NOT NULL,
    task_input_reference   VARCHAR(128) NOT NULL,
    worker_id              VARCHAR(128) NOT NULL,
    duration_millis        BIGINT NOT NULL,
    outcome                VARCHAR(32) NOT NULL,
    configuration_version  VARCHAR(64) NOT NULL,
    recorded_at            TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT fk_ab_arm_configuration
        FOREIGN KEY (configuration_version) REFERENCES measurement_configuration_window (configuration_version),
    CONSTRAINT uq_ab_arm_correlation_arm UNIQUE (correlation_id, arm),
    CONSTRAINT chk_ab_arm_value CHECK (arm IN ('A', 'B')),
    CONSTRAINT chk_ab_arm_duration CHECK (duration_millis >= 0),
    CONSTRAINT chk_ab_arm_outcome CHECK (outcome IN ('COMPLETED', 'FAILED', 'CANCELLED'))
);

CREATE INDEX IF NOT EXISTS idx_ab_arm_correlation
    ON ab_arm_outcome (correlation_id);

CREATE INDEX IF NOT EXISTS idx_ab_arm_configuration
    ON ab_arm_outcome (configuration_version);
