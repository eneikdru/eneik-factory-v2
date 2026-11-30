-- Evidence baseline: pool dispatch telemetry and A/B outcome storage.
-- Version reserved by the orchestrator; do not renumber.

CREATE TABLE pool_dispatch_evidence (
    id                    BIGSERIAL PRIMARY KEY,
    task_identity         VARCHAR(128) NOT NULL,
    attempt_number        INTEGER      NOT NULL,
    worker_id             VARCHAR(128) NOT NULL,
    duration_ms           BIGINT       NOT NULL,
    outcome               VARCHAR(32)  NOT NULL,
    configuration_version VARCHAR(64)  NOT NULL,
    correlation_id        VARCHAR(128),
    task_input_ref        VARCHAR(256),
    recorded_at           TIMESTAMPTZ  NOT NULL DEFAULT now(),
    CONSTRAINT ck_pool_dispatch_outcome
        CHECK (outcome IN ('COMPLETED', 'FAILED', 'REQUEUED', 'CANCELLED')),
    CONSTRAINT ck_pool_dispatch_duration
        CHECK (duration_ms >= 0),
    CONSTRAINT ck_pool_dispatch_attempt
        CHECK (attempt_number >= 1),
    CONSTRAINT uq_pool_dispatch_attempt
        UNIQUE (task_identity, attempt_number)
);

CREATE INDEX ix_pool_dispatch_task_identity
    ON pool_dispatch_evidence (task_identity);

CREATE INDEX ix_pool_dispatch_correlation
    ON pool_dispatch_evidence (correlation_id);

CREATE INDEX ix_pool_dispatch_config_window
    ON pool_dispatch_evidence (configuration_version, recorded_at);

CREATE TABLE ab_run_outcome (
    id                    BIGSERIAL PRIMARY KEY,
    correlation_id        VARCHAR(128) NOT NULL,
    arm                   VARCHAR(16)  NOT NULL,
    task_input_ref        VARCHAR(256) NOT NULL,
    worker_id             VARCHAR(128) NOT NULL,
    duration_ms           BIGINT       NOT NULL,
    outcome               VARCHAR(32)  NOT NULL,
    configuration_version VARCHAR(64)  NOT NULL,
    recorded_at           TIMESTAMPTZ  NOT NULL DEFAULT now(),
    CONSTRAINT ck_ab_run_arm
        CHECK (arm IN ('CONTROL', 'TREATMENT')),
    CONSTRAINT ck_ab_run_outcome
        CHECK (outcome IN ('COMPLETED', 'FAILED', 'REQUEUED', 'CANCELLED')),
    CONSTRAINT ck_ab_run_duration
        CHECK (duration_ms >= 0),
    CONSTRAINT uq_ab_run_correlation_arm
        UNIQUE (correlation_id, arm)
);

CREATE INDEX ix_ab_run_correlation
    ON ab_run_outcome (correlation_id);

CREATE INDEX ix_ab_run_config_window
    ON ab_run_outcome (configuration_version, recorded_at);
