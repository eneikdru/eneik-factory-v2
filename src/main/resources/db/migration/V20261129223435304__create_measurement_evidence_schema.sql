-- Measurement evidence schema: pool dispatch + A/B outcome storage with configuration versioning.
-- Additive only; every object is created IF NOT EXISTS so this migration is safe to apply
-- alongside sibling branches that may already have created overlapping objects.

CREATE TABLE IF NOT EXISTS configuration_window (
    configuration_version VARCHAR(64) PRIMARY KEY,
    opened_at             TIMESTAMP WITH TIME ZONE NOT NULL,
    closed_at             TIMESTAMP WITH TIME ZONE,
    CONSTRAINT ck_configuration_window_order
        CHECK (closed_at IS NULL OR closed_at >= opened_at)
);

CREATE TABLE IF NOT EXISTS task_identity (
    task_id      VARCHAR(64) PRIMARY KEY,
    created_at   TIMESTAMP WITH TIME ZONE NOT NULL
);

CREATE TABLE IF NOT EXISTS pool_dispatch_evidence (
    dispatch_id            VARCHAR(64) PRIMARY KEY,
    task_id                VARCHAR(64) NOT NULL,
    worker_id              VARCHAR(128) NOT NULL,
    attempt_number         INTEGER NOT NULL,
    duration_millis        BIGINT NOT NULL,
    outcome                VARCHAR(32) NOT NULL,
    configuration_version  VARCHAR(64) NOT NULL,
    correlation_id         VARCHAR(64),
    task_input_ref         VARCHAR(256),
    recorded_at            TIMESTAMP WITH TIME ZONE NOT NULL,
    CONSTRAINT fk_pool_dispatch_task
        FOREIGN KEY (task_id) REFERENCES task_identity (task_id),
    CONSTRAINT fk_pool_dispatch_configuration
        FOREIGN KEY (configuration_version) REFERENCES configuration_window (configuration_version),
    CONSTRAINT ck_pool_dispatch_duration
        CHECK (duration_millis >= 0),
    CONSTRAINT ck_pool_dispatch_attempt
        CHECK (attempt_number >= 1),
    CONSTRAINT ck_pool_dispatch_outcome
        CHECK (outcome IN ('COMPLETED', 'FAILED', 'CANCELLED', 'TIMED_OUT')),
    CONSTRAINT uq_pool_dispatch_task_attempt
        UNIQUE (task_id, attempt_number)
);

CREATE INDEX IF NOT EXISTS ix_pool_dispatch_configuration
    ON pool_dispatch_evidence (configuration_version);
CREATE INDEX IF NOT EXISTS ix_pool_dispatch_correlation
    ON pool_dispatch_evidence (correlation_id);
CREATE INDEX IF NOT EXISTS ix_pool_dispatch_task
    ON pool_dispatch_evidence (task_id);

CREATE TABLE IF NOT EXISTS ab_run_evidence (
    ab_evidence_id         VARCHAR(64) PRIMARY KEY,
    correlation_id         VARCHAR(64) NOT NULL,
    arm                    VARCHAR(16) NOT NULL,
    task_input_ref         VARCHAR(256) NOT NULL,
    worker_id              VARCHAR(128) NOT NULL,
    duration_millis        BIGINT NOT NULL,
    outcome                VARCHAR(32) NOT NULL,
    configuration_version  VARCHAR(64) NOT NULL,
    recorded_at            TIMESTAMP WITH TIME ZONE NOT NULL,
    CONSTRAINT fk_ab_run_configuration
        FOREIGN KEY (configuration_version) REFERENCES configuration_window (configuration_version),
    CONSTRAINT ck_ab_run_arm
        CHECK (arm IN ('CONTROL', 'TREATMENT')),
    CONSTRAINT ck_ab_run_duration
        CHECK (duration_millis >= 0),
    CONSTRAINT ck_ab_run_outcome
        CHECK (outcome IN ('COMPLETED', 'FAILED', 'CANCELLED', 'TIMED_OUT')),
    CONSTRAINT uq_ab_run_correlation_arm
        UNIQUE (correlation_id, arm)
);

CREATE INDEX IF NOT EXISTS ix_ab_run_correlation
    ON ab_run_evidence (correlation_id);
CREATE INDEX IF NOT EXISTS ix_ab_run_configuration
    ON ab_run_evidence (configuration_version);

CREATE TABLE IF NOT EXISTS task_attempt_link (
    task_id        VARCHAR(64) NOT NULL,
    dispatch_id    VARCHAR(64) NOT NULL,
    attempt_number INTEGER NOT NULL,
    linked_at      TIMESTAMP WITH TIME ZONE NOT NULL,
    CONSTRAINT pk_task_attempt_link PRIMARY KEY (task_id, dispatch_id),
    CONSTRAINT fk_task_attempt_link_task
        FOREIGN KEY (task_id) REFERENCES task_identity (task_id),
    CONSTRAINT fk_task_attempt_link_dispatch
        FOREIGN KEY (dispatch_id) REFERENCES pool_dispatch_evidence (dispatch_id),
    CONSTRAINT ck_task_attempt_link_attempt
        CHECK (attempt_number >= 1)
);

CREATE INDEX IF NOT EXISTS ix_task_attempt_link_task
    ON task_attempt_link (task_id);
