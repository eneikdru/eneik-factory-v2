-- Measurement evidence baseline: pool dispatch attempts, Shadow A/B runs, calibration windows.
-- Reserved Flyway version supplied by the orchestrator; do not renumber.

CREATE TABLE task_identity (
    id              BIGSERIAL    PRIMARY KEY,
    external_ref    VARCHAR(128) NOT NULL,
    created_at      TIMESTAMPTZ  NOT NULL DEFAULT now(),
    CONSTRAINT uq_task_identity_external_ref UNIQUE (external_ref)
);

CREATE TABLE dispatch_attempt (
    id                    BIGSERIAL    PRIMARY KEY,
    task_identity_id      BIGINT       NOT NULL,
    attempt_no            INTEGER      NOT NULL,
    worker_id             VARCHAR(128) NOT NULL,
    duration_ms           BIGINT       NOT NULL,
    outcome               VARCHAR(16)  NOT NULL,
    config_version        VARCHAR(64)  NOT NULL,
    status                VARCHAR(16)  NOT NULL DEFAULT 'OPEN',
    started_at            TIMESTAMPTZ  NOT NULL DEFAULT now(),
    finished_at           TIMESTAMPTZ  NULL,
    CONSTRAINT fk_dispatch_attempt_task_identity
        FOREIGN KEY (task_identity_id) REFERENCES task_identity (id),
    CONSTRAINT ck_dispatch_attempt_outcome
        CHECK (outcome IN ('SUCCESS', 'FAILURE', 'ABORTED')),
    CONSTRAINT ck_dispatch_attempt_status
        CHECK (status IN ('OPEN', 'CLOSED')),
    CONSTRAINT ck_dispatch_attempt_duration
        CHECK (duration_ms >= 0),
    CONSTRAINT uq_dispatch_attempt_identity_attempt
        UNIQUE (task_identity_id, attempt_no)
);

CREATE INDEX ix_dispatch_attempt_config_version
    ON dispatch_attempt (config_version);
CREATE INDEX ix_dispatch_attempt_task_identity
    ON dispatch_attempt (task_identity_id);

CREATE TABLE ab_run (
    id                BIGSERIAL    PRIMARY KEY,
    correlation_id    VARCHAR(128) NOT NULL,
    arm               VARCHAR(16)  NOT NULL,
    task_input_ref    VARCHAR(256) NOT NULL,
    dispatch_attempt_id BIGINT     NOT NULL,
    config_version    VARCHAR(64)  NOT NULL,
    created_at        TIMESTAMPTZ  NOT NULL DEFAULT now(),
    CONSTRAINT fk_ab_run_dispatch_attempt
        FOREIGN KEY (dispatch_attempt_id) REFERENCES dispatch_attempt (id),
    CONSTRAINT ck_ab_run_arm
        CHECK (arm IN ('CONTROL', 'TREATMENT')),
    CONSTRAINT uq_ab_run_correlation_arm
        UNIQUE (correlation_id, arm)
);

CREATE INDEX ix_ab_run_correlation_id
    ON ab_run (correlation_id);
CREATE INDEX ix_ab_run_task_input_ref
    ON ab_run (task_input_ref);

CREATE TABLE calibration_window (
    id              BIGSERIAL    PRIMARY KEY,
    config_version  VARCHAR(64)  NOT NULL,
    window_start    TIMESTAMPTZ  NOT NULL,
    window_end      TIMESTAMPTZ  NOT NULL,
    is_complete     BOOLEAN      NOT NULL DEFAULT FALSE,
    created_at      TIMESTAMPTZ  NOT NULL DEFAULT now(),
    CONSTRAINT ck_calibration_window_order
        CHECK (window_end > window_start),
    CONSTRAINT uq_calibration_window_version_start
        UNIQUE (config_version, window_start)
);

CREATE INDEX ix_calibration_window_complete
    ON calibration_window (config_version, is_complete);
