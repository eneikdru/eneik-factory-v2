-- Measurement evidence baseline: pool dispatch and A/B outcome storage.
-- Reserved Flyway version V20261129223435304 (orchestrator-assigned, unique by construction).

CREATE TABLE measurement_configuration (
    configuration_version VARCHAR(64) PRIMARY KEY,
    window_started_at     TIMESTAMP WITH TIME ZONE NOT NULL,
    window_closed_at      TIMESTAMP WITH TIME ZONE,
    description           VARCHAR(512)
);

CREATE TABLE measurement_dispatch (
    id                    BIGSERIAL PRIMARY KEY,
    task_identity         VARCHAR(128) NOT NULL,
    correlation_id        VARCHAR(128) NOT NULL,
    worker_id             VARCHAR(128) NOT NULL,
    configuration_version VARCHAR(64) NOT NULL,
    task_input_ref        VARCHAR(512) NOT NULL,
    attempt_number        INTEGER NOT NULL DEFAULT 1,
    outcome               VARCHAR(16) NOT NULL,
    duration_millis       BIGINT NOT NULL,
    recorded_at           TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT fk_dispatch_configuration
        FOREIGN KEY (configuration_version) REFERENCES measurement_configuration (configuration_version),
    CONSTRAINT ck_dispatch_outcome
        CHECK (outcome IN ('SUCCESS', 'FAILURE', 'REQUEUED')),
    CONSTRAINT ck_dispatch_duration
        CHECK (duration_millis >= 0),
    CONSTRAINT ck_dispatch_attempt
        CHECK (attempt_number >= 1)
);

CREATE INDEX ix_dispatch_task_identity ON measurement_dispatch (task_identity);
CREATE INDEX ix_dispatch_correlation ON measurement_dispatch (correlation_id);
CREATE INDEX ix_dispatch_configuration ON measurement_dispatch (configuration_version);

CREATE TABLE measurement_ab_arm (
    id                    BIGSERIAL PRIMARY KEY,
    correlation_id        VARCHAR(128) NOT NULL,
    arm                   VARCHAR(8) NOT NULL,
    task_input_ref        VARCHAR(512) NOT NULL,
    worker_id             VARCHAR(128) NOT NULL,
    configuration_version VARCHAR(64) NOT NULL,
    outcome               VARCHAR(16) NOT NULL,
    duration_millis       BIGINT NOT NULL,
    recorded_at           TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT fk_ab_arm_configuration
        FOREIGN KEY (configuration_version) REFERENCES measurement_configuration (configuration_version),
    CONSTRAINT ck_ab_arm_arm
        CHECK (arm IN ('A', 'B')),
    CONSTRAINT ck_ab_arm_outcome
        CHECK (outcome IN ('SUCCESS', 'FAILURE')),
    CONSTRAINT ck_ab_arm_duration
        CHECK (duration_millis >= 0),
    CONSTRAINT uq_ab_arm_correlation_arm UNIQUE (correlation_id, arm)
);

CREATE INDEX ix_ab_arm_correlation ON measurement_ab_arm (correlation_id);
