-- Measurement evidence storage for pool dispatch and Shadow A/B runs.
-- Stores worker id, duration, outcome and the configuration version in force,
-- links requeued attempts to one task identity, and scopes calibration
-- queries to complete configuration windows.

CREATE TABLE configuration_window (
    id                BIGSERIAL    PRIMARY KEY,
    config_version    VARCHAR(64)  NOT NULL,
    opened_at         TIMESTAMPTZ  NOT NULL,
    closed_at         TIMESTAMPTZ  NULL,
    is_complete       BOOLEAN      NOT NULL DEFAULT FALSE,
    CONSTRAINT uq_configuration_window_version UNIQUE (config_version),
    CONSTRAINT ck_configuration_window_span
        CHECK (closed_at IS NULL OR closed_at >= opened_at),
    CONSTRAINT ck_configuration_window_complete
        CHECK (NOT is_complete OR closed_at IS NOT NULL)
);

CREATE TABLE dispatch_attempt (
    id                 BIGSERIAL    PRIMARY KEY,
    task_identity      VARCHAR(128) NOT NULL,
    attempt_number     INTEGER      NOT NULL,
    worker_id          VARCHAR(128) NOT NULL,
    outcome            VARCHAR(32)  NOT NULL,
    duration_ms        BIGINT       NOT NULL,
    config_version     VARCHAR(64)  NOT NULL,
    correlation_id     VARCHAR(128) NULL,
    task_input_ref     VARCHAR(256) NOT NULL,
    started_at         TIMESTAMPTZ  NOT NULL,
    finished_at        TIMESTAMPTZ  NOT NULL,
    CONSTRAINT fk_dispatch_attempt_config
        FOREIGN KEY (config_version) REFERENCES configuration_window (config_version),
    CONSTRAINT uq_dispatch_attempt_identity
        UNIQUE (task_identity, attempt_number),
    CONSTRAINT ck_dispatch_attempt_number CHECK (attempt_number >= 1),
    CONSTRAINT ck_dispatch_attempt_duration CHECK (duration_ms >= 0),
    CONSTRAINT ck_dispatch_attempt_outcome
        CHECK (outcome IN ('COMPLETED', 'FAILED', 'CANCELLED')),
    CONSTRAINT ck_dispatch_attempt_span CHECK (finished_at >= started_at)
);

CREATE INDEX ix_dispatch_attempt_task_identity
    ON dispatch_attempt (task_identity);
CREATE INDEX ix_dispatch_attempt_config_version
    ON dispatch_attempt (config_version);
CREATE INDEX ix_dispatch_attempt_correlation
    ON dispatch_attempt (correlation_id);

CREATE TABLE ab_run_outcome (
    id                 BIGSERIAL    PRIMARY KEY,
    correlation_id     VARCHAR(128) NOT NULL,
    arm                VARCHAR(16)  NOT NULL,
    dispatch_attempt_id BIGINT      NOT NULL,
    task_input_ref     VARCHAR(256) NOT NULL,
    config_version     VARCHAR(64)  NOT NULL,
    outcome            VARCHAR(32)  NOT NULL,
    score              NUMERIC(12, 6) NULL,
    recorded_at        TIMESTAMPTZ  NOT NULL,
    CONSTRAINT fk_ab_run_outcome_attempt
        FOREIGN KEY (dispatch_attempt_id) REFERENCES dispatch_attempt (id),
    CONSTRAINT fk_ab_run_outcome_config
        FOREIGN KEY (config_version) REFERENCES configuration_window (config_version),
    CONSTRAINT uq_ab_run_outcome_arm
        UNIQUE (correlation_id, arm),
    CONSTRAINT ck_ab_run_outcome_arm CHECK (arm IN ('CONTROL', 'TREATMENT')),
    CONSTRAINT ck_ab_run_outcome_outcome
        CHECK (outcome IN ('COMPLETED', 'FAILED', 'CANCELLED'))
);

CREATE INDEX ix_ab_run_outcome_correlation
    ON ab_run_outcome (correlation_id);
CREATE INDEX ix_ab_run_outcome_config_version
    ON ab_run_outcome (config_version);

-- Calibration reads only evidence from complete configuration windows.
CREATE VIEW calibration_evidence AS
SELECT
    d.id                AS dispatch_attempt_id,
    d.task_identity,
    d.attempt_number,
    d.worker_id,
    d.outcome,
    d.duration_ms,
    d.config_version,
    d.correlation_id,
    d.task_input_ref,
    d.started_at,
    d.finished_at
FROM dispatch_attempt d
JOIN configuration_window w ON w.config_version = d.config_version
WHERE w.is_complete = TRUE;
