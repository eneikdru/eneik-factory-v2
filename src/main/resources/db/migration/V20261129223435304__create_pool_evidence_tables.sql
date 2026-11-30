-- Evidence baseline: pool dispatch telemetry and Shadow A/B run outcomes.
-- Every dispatch, every attempt, and every A/B arm outcome is stored together
-- with the configuration version in force, so scoring and calibration operate
-- on recorded evidence rather than impressions.

CREATE TABLE pool_dispatch (
    id                  BIGSERIAL    PRIMARY KEY,
    task_identity       VARCHAR(128) NOT NULL,
    correlation_id      VARCHAR(128) NOT NULL,
    worker_id           VARCHAR(128) NOT NULL,
    config_version      VARCHAR(64)  NOT NULL,
    dispatched_at       TIMESTAMPTZ  NOT NULL,
    CONSTRAINT uq_pool_dispatch_correlation UNIQUE (correlation_id)
);

CREATE INDEX ix_pool_dispatch_task_identity ON pool_dispatch (task_identity);
CREATE INDEX ix_pool_dispatch_config_version ON pool_dispatch (config_version);

CREATE TABLE pool_dispatch_attempt (
    id                  BIGSERIAL    PRIMARY KEY,
    dispatch_id         BIGINT       NOT NULL REFERENCES pool_dispatch (id) ON DELETE CASCADE,
    task_identity       VARCHAR(128) NOT NULL,
    attempt_no          INTEGER      NOT NULL CHECK (attempt_no >= 1),
    worker_id           VARCHAR(128) NOT NULL,
    outcome             VARCHAR(32)  NOT NULL CHECK (outcome IN ('SUCCEEDED', 'FAILED', 'ABANDONED')),
    duration_ms         BIGINT       NOT NULL CHECK (duration_ms >= 0),
    config_version      VARCHAR(64)  NOT NULL,
    recorded_at         TIMESTAMPTZ  NOT NULL,
    CONSTRAINT uq_pool_dispatch_attempt UNIQUE (dispatch_id, attempt_no)
);

CREATE INDEX ix_pool_dispatch_attempt_task_identity ON pool_dispatch_attempt (task_identity);
CREATE INDEX ix_pool_dispatch_attempt_config_version ON pool_dispatch_attempt (config_version);

CREATE TABLE ab_run (
    id                  BIGSERIAL    PRIMARY KEY,
    correlation_id      VARCHAR(128) NOT NULL,
    task_input_ref      VARCHAR(256) NOT NULL,
    config_version      VARCHAR(64)  NOT NULL,
    window_started_at   TIMESTAMPTZ  NOT NULL,
    window_closed_at    TIMESTAMPTZ  NULL,
    CONSTRAINT uq_ab_run_correlation UNIQUE (correlation_id),
    CONSTRAINT ck_ab_run_window_order CHECK (window_closed_at IS NULL OR window_closed_at >= window_started_at)
);

CREATE INDEX ix_ab_run_config_version ON ab_run (config_version);

CREATE TABLE ab_run_arm_outcome (
    id                  BIGSERIAL    PRIMARY KEY,
    ab_run_id           BIGINT       NOT NULL REFERENCES ab_run (id) ON DELETE CASCADE,
    arm                 VARCHAR(16)  NOT NULL CHECK (arm IN ('CONTROL', 'TREATMENT')),
    worker_id           VARCHAR(128) NOT NULL,
    outcome             VARCHAR(32)  NOT NULL CHECK (outcome IN ('SUCCEEDED', 'FAILED', 'ABANDONED')),
    duration_ms         BIGINT       NOT NULL CHECK (duration_ms >= 0),
    config_version      VARCHAR(64)  NOT NULL,
    recorded_at         TIMESTAMPTZ  NOT NULL,
    CONSTRAINT uq_ab_run_arm_outcome UNIQUE (ab_run_id, arm)
);

CREATE INDEX ix_ab_run_arm_outcome_config_version ON ab_run_arm_outcome (config_version);
