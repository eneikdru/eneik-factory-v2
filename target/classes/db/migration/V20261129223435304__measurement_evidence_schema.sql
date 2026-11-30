-- Measurement evidence schema: pool dispatch attempts, Shadow A/B runs, calibration windows.
-- Role: BARCAN-TAG-08. Single migration, orchestrator-reserved version.

CREATE TABLE calibration_window (
    id                BIGSERIAL    PRIMARY KEY,
    window_key        VARCHAR(128) NOT NULL,
    config_version    VARCHAR(64)  NOT NULL,
    opened_at         TIMESTAMPTZ  NOT NULL,
    closed_at         TIMESTAMPTZ  NULL,
    CONSTRAINT uq_calibration_window_key UNIQUE (window_key),
    CONSTRAINT ck_calibration_window_order CHECK (closed_at IS NULL OR closed_at > opened_at)
);

CREATE TABLE dispatch_attempt (
    id                BIGSERIAL    PRIMARY KEY,
    task_identity     VARCHAR(128) NOT NULL,
    attempt_no        INTEGER      NOT NULL,
    worker_id         VARCHAR(128) NOT NULL,
    outcome           VARCHAR(16)  NOT NULL,
    duration_ms       BIGINT       NOT NULL,
    config_version    VARCHAR(64)  NOT NULL,
    correlation_id    VARCHAR(128) NULL,
    calibration_window_id BIGINT   NULL,
    recorded_at       TIMESTAMPTZ  NOT NULL DEFAULT now(),
    CONSTRAINT uq_dispatch_attempt_identity UNIQUE (task_identity, attempt_no),
    CONSTRAINT ck_dispatch_attempt_no CHECK (attempt_no >= 1),
    CONSTRAINT ck_dispatch_attempt_duration CHECK (duration_ms >= 0),
    CONSTRAINT ck_dispatch_attempt_outcome CHECK (outcome IN ('completed', 'failed', 'requeued')),
    CONSTRAINT fk_dispatch_attempt_window FOREIGN KEY (calibration_window_id)
        REFERENCES calibration_window (id)
);

CREATE INDEX ix_dispatch_attempt_task_identity ON dispatch_attempt (task_identity);
CREATE INDEX ix_dispatch_attempt_correlation ON dispatch_attempt (correlation_id);
CREATE INDEX ix_dispatch_attempt_config_version ON dispatch_attempt (config_version, recorded_at);

CREATE TABLE ab_run (
    id                BIGSERIAL    PRIMARY KEY,
    correlation_id    VARCHAR(128) NOT NULL,
    arm               VARCHAR(16)  NOT NULL,
    task_input_ref    VARCHAR(256) NOT NULL,
    dispatch_attempt_id BIGINT     NOT NULL,
    outcome           VARCHAR(16)  NOT NULL,
    config_version    VARCHAR(64)  NOT NULL,
    calibration_window_id BIGINT   NULL,
    recorded_at       TIMESTAMPTZ  NOT NULL DEFAULT now(),
    CONSTRAINT uq_ab_run_correlation_arm UNIQUE (correlation_id, arm),
    CONSTRAINT ck_ab_run_arm CHECK (arm IN ('control', 'treatment')),
    CONSTRAINT ck_ab_run_outcome CHECK (outcome IN ('completed', 'failed')),
    CONSTRAINT fk_ab_run_attempt FOREIGN KEY (dispatch_attempt_id)
        REFERENCES dispatch_attempt (id),
    CONSTRAINT fk_ab_run_window FOREIGN KEY (calibration_window_id)
        REFERENCES calibration_window (id)
);

CREATE INDEX ix_ab_run_correlation ON ab_run (correlation_id);
CREATE INDEX ix_ab_run_window ON ab_run (calibration_window_id);
