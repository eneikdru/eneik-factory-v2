-- Measurement evidence storage for pool dispatch and Shadow A/B runs.
-- BARCAN-TAG-08: every dispatch attempt and A/B arm outcome is stored together
-- with the configuration version in force, so scoring and calibration operate
-- on evidence rather than impressions.

CREATE TABLE configuration_window (
    configuration_version VARCHAR(64) PRIMARY KEY,
    opened_at             TIMESTAMPTZ NOT NULL,
    closed_at             TIMESTAMPTZ,
    is_complete           BOOLEAN     NOT NULL DEFAULT FALSE,
    CONSTRAINT chk_configuration_window_complete
        CHECK (NOT is_complete OR closed_at IS NOT NULL)
);

CREATE TABLE dispatch_attempt (
    attempt_id            BIGSERIAL   PRIMARY KEY,
    task_id               VARCHAR(128) NOT NULL,
    attempt_ordinal       INTEGER     NOT NULL,
    worker_id             VARCHAR(128) NOT NULL,
    outcome               VARCHAR(32) NOT NULL,
    duration_ms           BIGINT      NOT NULL,
    configuration_version VARCHAR(64) NOT NULL,
    started_at            TIMESTAMPTZ NOT NULL,
    finished_at           TIMESTAMPTZ,
    CONSTRAINT fk_dispatch_attempt_configuration
        FOREIGN KEY (configuration_version) REFERENCES configuration_window (configuration_version),
    CONSTRAINT uq_dispatch_attempt_task_ordinal
        UNIQUE (task_id, attempt_ordinal),
    CONSTRAINT chk_dispatch_attempt_outcome
        CHECK (outcome IN ('COMPLETED', 'FAILED', 'REQUEUED')),
    CONSTRAINT chk_dispatch_attempt_duration
        CHECK (duration_ms >= 0)
);

CREATE INDEX idx_dispatch_attempt_task_id
    ON dispatch_attempt (task_id);

CREATE INDEX idx_dispatch_attempt_configuration
    ON dispatch_attempt (configuration_version, finished_at);

CREATE TABLE ab_arm_outcome (
    arm_outcome_id        BIGSERIAL   PRIMARY KEY,
    correlation_id        VARCHAR(128) NOT NULL,
    task_input_ref        VARCHAR(256) NOT NULL,
    arm                   VARCHAR(16) NOT NULL,
    worker_id             VARCHAR(128) NOT NULL,
    outcome               VARCHAR(32) NOT NULL,
    duration_ms           BIGINT      NOT NULL,
    configuration_version VARCHAR(64) NOT NULL,
    recorded_at           TIMESTAMPTZ NOT NULL,
    CONSTRAINT fk_ab_arm_outcome_configuration
        FOREIGN KEY (configuration_version) REFERENCES configuration_window (configuration_version),
    CONSTRAINT uq_ab_arm_outcome_correlation_arm
        UNIQUE (correlation_id, arm),
    CONSTRAINT chk_ab_arm_outcome_arm
        CHECK (arm IN ('A', 'B')),
    CONSTRAINT chk_ab_arm_outcome_outcome
        CHECK (outcome IN ('COMPLETED', 'FAILED')),
    CONSTRAINT chk_ab_arm_outcome_duration
        CHECK (duration_ms >= 0)
);

CREATE INDEX idx_ab_arm_outcome_correlation
    ON ab_arm_outcome (correlation_id);

CREATE INDEX idx_ab_arm_outcome_configuration
    ON ab_arm_outcome (configuration_version, recorded_at);
