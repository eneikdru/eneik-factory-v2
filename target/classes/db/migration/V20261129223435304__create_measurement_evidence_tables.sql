-- Measurement evidence storage: pool dispatch outcomes and Shadow A/B runs.
-- Every record carries the configuration version in force at dispatch time so
-- scoring and weight calibration operate on evidence, not impressions.

CREATE TABLE configuration_window (
    config_version   VARCHAR(64)  PRIMARY KEY,
    opened_at        TIMESTAMPTZ  NOT NULL,
    closed_at        TIMESTAMPTZ,
    is_complete      BOOLEAN      NOT NULL DEFAULT FALSE,
    CONSTRAINT chk_configuration_window_closed_after_opened
        CHECK (closed_at IS NULL OR closed_at >= opened_at),
    CONSTRAINT chk_configuration_window_complete_requires_close
        CHECK (is_complete = FALSE OR closed_at IS NOT NULL)
);

CREATE TABLE task_identity (
    task_id          VARCHAR(128) PRIMARY KEY,
    input_ref        VARCHAR(512) NOT NULL,
    created_at       TIMESTAMPTZ  NOT NULL DEFAULT now()
);

CREATE TABLE dispatch_attempt (
    attempt_id       BIGSERIAL    PRIMARY KEY,
    task_id          VARCHAR(128) NOT NULL REFERENCES task_identity (task_id),
    attempt_no       INTEGER      NOT NULL,
    worker_id        VARCHAR(128) NOT NULL,
    outcome          VARCHAR(16)  NOT NULL,
    duration_ms      BIGINT       NOT NULL,
    config_version   VARCHAR(64)  NOT NULL REFERENCES configuration_window (config_version),
    started_at       TIMESTAMPTZ  NOT NULL,
    finished_at      TIMESTAMPTZ  NOT NULL,
    CONSTRAINT uq_dispatch_attempt_task_attempt UNIQUE (task_id, attempt_no),
    CONSTRAINT chk_dispatch_attempt_outcome
        CHECK (outcome IN ('completed', 'failed', 'requeued')),
    CONSTRAINT chk_dispatch_attempt_duration_non_negative
        CHECK (duration_ms >= 0),
    CONSTRAINT chk_dispatch_attempt_finished_after_started
        CHECK (finished_at >= started_at)
);

CREATE INDEX idx_dispatch_attempt_config_version
    ON dispatch_attempt (config_version);
CREATE INDEX idx_dispatch_attempt_task_id
    ON dispatch_attempt (task_id);

CREATE TABLE ab_run (
    ab_run_id        BIGSERIAL    PRIMARY KEY,
    correlation_id   VARCHAR(128) NOT NULL,
    arm              VARCHAR(16)  NOT NULL,
    task_id          VARCHAR(128) NOT NULL REFERENCES task_identity (task_id),
    input_ref        VARCHAR(512) NOT NULL,
    attempt_id       BIGINT       REFERENCES dispatch_attempt (attempt_id),
    config_version   VARCHAR(64)  NOT NULL REFERENCES configuration_window (config_version),
    created_at       TIMESTAMPTZ  NOT NULL DEFAULT now(),
    CONSTRAINT uq_ab_run_correlation_arm UNIQUE (correlation_id, arm),
    CONSTRAINT chk_ab_run_arm CHECK (arm IN ('control', 'treatment'))
);

CREATE INDEX idx_ab_run_correlation_id ON ab_run (correlation_id);
CREATE INDEX idx_ab_run_config_version ON ab_run (config_version);
