-- Measurement evidence storage: pool dispatch attempts and Shadow A/B runs.
-- One row per attempt/arm so that requeues and A/B arms are individually auditable
-- while remaining linked to a single task identity / correlation id.

CREATE TABLE dispatch_attempt (
    attempt_id            BIGSERIAL    PRIMARY KEY,
    task_identity         VARCHAR(128) NOT NULL,
    attempt_ordinal       INTEGER      NOT NULL,
    worker_id             VARCHAR(128) NOT NULL,
    outcome               VARCHAR(16)  NOT NULL,
    duration_millis       BIGINT       NOT NULL,
    config_version        VARCHAR(64)  NOT NULL,
    config_window_closed  BOOLEAN      NOT NULL DEFAULT FALSE,
    started_at            TIMESTAMPTZ  NOT NULL,
    finished_at           TIMESTAMPTZ  NOT NULL,
    CONSTRAINT dispatch_attempt_outcome_chk
        CHECK (outcome IN ('COMPLETED', 'FAILED', 'REQUEUED')),
    CONSTRAINT dispatch_attempt_duration_chk
        CHECK (duration_millis >= 0),
    CONSTRAINT dispatch_attempt_ordinal_chk
        CHECK (attempt_ordinal >= 1),
    CONSTRAINT dispatch_attempt_window_chk
        CHECK (finished_at >= started_at),
    CONSTRAINT dispatch_attempt_identity_ordinal_uq
        UNIQUE (task_identity, attempt_ordinal)
);

CREATE INDEX dispatch_attempt_task_identity_idx
    ON dispatch_attempt (task_identity);

CREATE INDEX dispatch_attempt_config_version_idx
    ON dispatch_attempt (config_version, config_window_closed);

CREATE TABLE ab_run (
    ab_run_id             BIGSERIAL    PRIMARY KEY,
    correlation_id        VARCHAR(128) NOT NULL,
    arm                   VARCHAR(16)  NOT NULL,
    task_input_ref        VARCHAR(256) NOT NULL,
    worker_id             VARCHAR(128) NOT NULL,
    outcome               VARCHAR(16)  NOT NULL,
    duration_millis       BIGINT       NOT NULL,
    config_version        VARCHAR(64)  NOT NULL,
    config_window_closed  BOOLEAN      NOT NULL DEFAULT FALSE,
    started_at            TIMESTAMPTZ  NOT NULL,
    finished_at           TIMESTAMPTZ  NOT NULL,
    CONSTRAINT ab_run_arm_chk
        CHECK (arm IN ('CONTROL', 'TREATMENT')),
    CONSTRAINT ab_run_outcome_chk
        CHECK (outcome IN ('COMPLETED', 'FAILED')),
    CONSTRAINT ab_run_duration_chk
        CHECK (duration_millis >= 0),
    CONSTRAINT ab_run_window_chk
        CHECK (finished_at >= started_at),
    CONSTRAINT ab_run_correlation_arm_uq
        UNIQUE (correlation_id, arm)
);

CREATE INDEX ab_run_correlation_id_idx
    ON ab_run (correlation_id);

CREATE INDEX ab_run_config_version_idx
    ON ab_run (config_version, config_window_closed);

-- Calibration must only consume evidence from a complete configuration window.
CREATE VIEW calibration_evidence AS
SELECT
    'DISPATCH'::VARCHAR(16) AS evidence_kind,
    da.task_identity        AS correlation_id,
    da.worker_id            AS worker_id,
    da.outcome              AS outcome,
    da.duration_millis      AS duration_millis,
    da.config_version       AS config_version
FROM dispatch_attempt da
WHERE da.config_window_closed = TRUE
UNION ALL
SELECT
    'AB_RUN'::VARCHAR(16)   AS evidence_kind,
    ar.correlation_id       AS correlation_id,
    ar.worker_id            AS worker_id,
    ar.outcome              AS outcome,
    ar.duration_millis      AS duration_millis,
    ar.config_version       AS config_version
FROM ab_run ar
WHERE ar.config_window_closed = TRUE;
