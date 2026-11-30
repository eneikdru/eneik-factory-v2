-- Measurement evidence storage for pool dispatch and Shadow A/B outcomes.
-- BARCAN-TAG-08: normalized (3NF) evidence baseline for scoring and calibration.

CREATE TABLE task_identity (
    id              BIGSERIAL PRIMARY KEY,
    external_ref    VARCHAR(255) NOT NULL,
    created_at      TIMESTAMPTZ  NOT NULL DEFAULT now(),
    CONSTRAINT uq_task_identity_external_ref UNIQUE (external_ref)
);

CREATE TABLE configuration_window (
    id              BIGSERIAL PRIMARY KEY,
    config_version  VARCHAR(128) NOT NULL,
    opened_at       TIMESTAMPTZ  NOT NULL,
    closed_at       TIMESTAMPTZ,
    CONSTRAINT uq_configuration_window_version UNIQUE (config_version),
    CONSTRAINT ck_configuration_window_order CHECK (closed_at IS NULL OR closed_at >= opened_at)
);

CREATE TABLE dispatch_attempt (
    id                    BIGSERIAL PRIMARY KEY,
    task_identity_id      BIGINT       NOT NULL REFERENCES task_identity (id),
    worker_id             VARCHAR(128) NOT NULL,
    attempt_no            INTEGER      NOT NULL,
    outcome               VARCHAR(32)  NOT NULL,
    duration_ms           BIGINT       NOT NULL,
    configuration_window_id BIGINT     NOT NULL REFERENCES configuration_window (id),
    started_at            TIMESTAMPTZ  NOT NULL,
    finished_at           TIMESTAMPTZ  NOT NULL,
    CONSTRAINT uq_dispatch_attempt_identity_no UNIQUE (task_identity_id, attempt_no),
    CONSTRAINT ck_dispatch_attempt_outcome CHECK (outcome IN ('COMPLETED', 'FAILED', 'CANCELLED')),
    CONSTRAINT ck_dispatch_attempt_duration CHECK (duration_ms >= 0),
    CONSTRAINT ck_dispatch_attempt_time_order CHECK (finished_at >= started_at)
);

CREATE INDEX ix_dispatch_attempt_identity ON dispatch_attempt (task_identity_id);
CREATE INDEX ix_dispatch_attempt_window ON dispatch_attempt (configuration_window_id);

CREATE TABLE ab_run (
    id                    BIGSERIAL PRIMARY KEY,
    correlation_id        VARCHAR(128) NOT NULL,
    task_identity_id      BIGINT       NOT NULL REFERENCES task_identity (id),
    task_input_ref        VARCHAR(512) NOT NULL,
    arm                   VARCHAR(16)  NOT NULL,
    worker_id             VARCHAR(128) NOT NULL,
    outcome               VARCHAR(32)  NOT NULL,
    duration_ms           BIGINT       NOT NULL,
    configuration_window_id BIGINT     NOT NULL REFERENCES configuration_window (id),
    recorded_at           TIMESTAMPTZ  NOT NULL DEFAULT now(),
    CONSTRAINT uq_ab_run_correlation_arm UNIQUE (correlation_id, arm),
    CONSTRAINT ck_ab_run_arm CHECK (arm IN ('A', 'B')),
    CONSTRAINT ck_ab_run_outcome CHECK (outcome IN ('COMPLETED', 'FAILED', 'CANCELLED')),
    CONSTRAINT ck_ab_run_duration CHECK (duration_ms >= 0)
);

CREATE INDEX ix_ab_run_correlation ON ab_run (correlation_id);
CREATE INDEX ix_ab_run_window ON ab_run (configuration_window_id);
