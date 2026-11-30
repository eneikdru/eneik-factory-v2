-- Pool evidence baseline: dispatch telemetry and Shadow A/B outcomes.
-- Version reserved by the orchestrator; do not renumber.

CREATE TABLE pool_dispatch_evidence (
    id                  BIGSERIAL PRIMARY KEY,
    task_identity       VARCHAR(128) NOT NULL,
    correlation_id      VARCHAR(128) NOT NULL,
    worker_id           VARCHAR(128) NOT NULL,
    task_input_ref      VARCHAR(256) NOT NULL,
    config_version      VARCHAR(64)  NOT NULL,
    outcome             VARCHAR(32)  NOT NULL,
    duration_ms         BIGINT       NOT NULL,
    attempt_no          INTEGER      NOT NULL DEFAULT 1,
    recorded_at         TIMESTAMPTZ  NOT NULL DEFAULT now(),
    CONSTRAINT ck_pool_dispatch_outcome
        CHECK (outcome IN ('SUCCESS', 'FAILURE', 'TIMEOUT', 'CANCELLED')),
    CONSTRAINT ck_pool_dispatch_duration
        CHECK (duration_ms >= 0),
    CONSTRAINT ck_pool_dispatch_attempt
        CHECK (attempt_no >= 1)
);

CREATE INDEX ix_pool_dispatch_task_identity
    ON pool_dispatch_evidence (task_identity);

CREATE INDEX ix_pool_dispatch_correlation
    ON pool_dispatch_evidence (correlation_id);

CREATE INDEX ix_pool_dispatch_config_window
    ON pool_dispatch_evidence (config_version, recorded_at);

CREATE TABLE ab_run_outcome (
    id                  BIGSERIAL PRIMARY KEY,
    correlation_id      VARCHAR(128) NOT NULL,
    arm                 VARCHAR(16)  NOT NULL,
    task_input_ref      VARCHAR(256) NOT NULL,
    worker_id           VARCHAR(128) NOT NULL,
    config_version      VARCHAR(64)  NOT NULL,
    outcome             VARCHAR(32)  NOT NULL,
    duration_ms         BIGINT       NOT NULL,
    recorded_at         TIMESTAMPTZ  NOT NULL DEFAULT now(),
    CONSTRAINT ck_ab_run_arm
        CHECK (arm IN ('CONTROL', 'TREATMENT')),
    CONSTRAINT ck_ab_run_outcome
        CHECK (outcome IN ('SUCCESS', 'FAILURE', 'TIMEOUT', 'CANCELLED')),
    CONSTRAINT ck_ab_run_duration
        CHECK (duration_ms >= 0),
    CONSTRAINT uq_ab_run_correlation_arm
        UNIQUE (correlation_id, arm)
);

CREATE INDEX ix_ab_run_correlation
    ON ab_run_outcome (correlation_id);

CREATE INDEX ix_ab_run_config_window
    ON ab_run_outcome (config_version, recorded_at);

CREATE TABLE task_attempt (
    id                  BIGSERIAL PRIMARY KEY,
    task_identity       VARCHAR(128) NOT NULL,
    attempt_no          INTEGER      NOT NULL,
    worker_id           VARCHAR(128) NOT NULL,
    config_version      VARCHAR(64)  NOT NULL,
    outcome             VARCHAR(32)  NOT NULL,
    duration_ms         BIGINT       NOT NULL,
    recorded_at         TIMESTAMPTZ  NOT NULL DEFAULT now(),
    CONSTRAINT ck_task_attempt_no
        CHECK (attempt_no >= 1),
    CONSTRAINT ck_task_attempt_outcome
        CHECK (outcome IN ('SUCCESS', 'FAILURE', 'TIMEOUT', 'CANCELLED')),
    CONSTRAINT ck_task_attempt_duration
        CHECK (duration_ms >= 0),
    CONSTRAINT uq_task_attempt_identity_no
        UNIQUE (task_identity, attempt_no)
);

CREATE INDEX ix_task_attempt_identity
    ON task_attempt (task_identity);
