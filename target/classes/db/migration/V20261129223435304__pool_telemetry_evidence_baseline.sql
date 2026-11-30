-- Evidence baseline: pool telemetry and A/B run outcome storage.
-- One dispatch attempt per row; attempts of the same logical task share task_identity.

CREATE TABLE pool_dispatch_record (
    id                  BIGSERIAL    PRIMARY KEY,
    task_identity       VARCHAR(128) NOT NULL,
    attempt_no          INTEGER      NOT NULL,
    correlation_id      VARCHAR(128) NOT NULL,
    worker_id           VARCHAR(128) NOT NULL,
    outcome             VARCHAR(32)  NOT NULL,
    duration_ms         BIGINT       NOT NULL,
    config_version      VARCHAR(64)  NOT NULL,
    config_window_id    VARCHAR(64)  NOT NULL,
    task_input_ref      VARCHAR(256) NOT NULL,
    started_at          TIMESTAMPTZ  NOT NULL,
    finished_at         TIMESTAMPTZ  NOT NULL,
    CONSTRAINT uq_pool_dispatch_attempt UNIQUE (task_identity, attempt_no),
    CONSTRAINT ck_pool_dispatch_outcome CHECK (outcome IN ('COMPLETED', 'FAILED', 'REQUEUED', 'CANCELLED')),
    CONSTRAINT ck_pool_dispatch_duration CHECK (duration_ms >= 0),
    CONSTRAINT ck_pool_dispatch_attempt_no CHECK (attempt_no >= 1),
    CONSTRAINT ck_pool_dispatch_window CHECK (finished_at >= started_at)
);

CREATE INDEX ix_pool_dispatch_config_window ON pool_dispatch_record (config_window_id);
CREATE INDEX ix_pool_dispatch_task_identity ON pool_dispatch_record (task_identity);
CREATE INDEX ix_pool_dispatch_correlation ON pool_dispatch_record (correlation_id);

-- Shadow A/B: both arms of one run share correlation_id and the identical task input reference.
CREATE TABLE ab_run_outcome (
    id                  BIGSERIAL    PRIMARY KEY,
    correlation_id      VARCHAR(128) NOT NULL,
    arm                 VARCHAR(16)  NOT NULL,
    task_input_ref      VARCHAR(256) NOT NULL,
    worker_id           VARCHAR(128) NOT NULL,
    outcome             VARCHAR(32)  NOT NULL,
    duration_ms         BIGINT       NOT NULL,
    config_version      VARCHAR(64)  NOT NULL,
    config_window_id    VARCHAR(64)  NOT NULL,
    recorded_at         TIMESTAMPTZ  NOT NULL,
    CONSTRAINT uq_ab_run_arm UNIQUE (correlation_id, arm),
    CONSTRAINT ck_ab_run_arm CHECK (arm IN ('CONTROL', 'TREATMENT')),
    CONSTRAINT ck_ab_run_outcome CHECK (outcome IN ('COMPLETED', 'FAILED', 'REQUEUED', 'CANCELLED')),
    CONSTRAINT ck_ab_run_duration CHECK (duration_ms >= 0)
);

CREATE INDEX ix_ab_run_config_window ON ab_run_outcome (config_window_id);
CREATE INDEX ix_ab_run_task_input_ref ON ab_run_outcome (task_input_ref);
