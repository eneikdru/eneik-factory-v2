-- Measurement evidence baseline: pool dispatch telemetry and Shadow A/B outcomes.
-- Role: BARCAN-TAG-08 (Data Engineer / DBA).
-- Normalized to 3NF: configuration identity, task identity, and attempt/outcome
-- facts are stored once each and referenced by key.

-- A configuration window is the interval during which one configuration version
-- was in force. Calibration may only read evidence from a COMPLETE window, i.e.
-- one whose closed_at is set; an open window is still accumulating evidence.
CREATE TABLE configuration_window (
    configuration_version VARCHAR(64)  NOT NULL,
    opened_at             TIMESTAMPTZ  NOT NULL,
    closed_at             TIMESTAMPTZ  NULL,
    CONSTRAINT pk_configuration_window PRIMARY KEY (configuration_version),
    CONSTRAINT ck_configuration_window_interval
        CHECK (closed_at IS NULL OR closed_at >= opened_at)
);

-- A task identity is stable across requeues and worker failures. Every attempt
-- for the same logical unit of work points at exactly one row here, which is
-- what links a retried attempt on another worker to its predecessor.
CREATE TABLE dispatch_task (
    task_identity   VARCHAR(128) NOT NULL,
    input_reference VARCHAR(256) NOT NULL,
    created_at      TIMESTAMPTZ  NOT NULL,
    CONSTRAINT pk_dispatch_task PRIMARY KEY (task_identity)
);

-- One row per worker attempt at a dispatched task. outcome is NULL while the
-- attempt is still running and is set exactly once when it completes or fails.
CREATE TABLE dispatch_attempt (
    attempt_id            BIGSERIAL    NOT NULL,
    task_identity         VARCHAR(128) NOT NULL,
    worker_id             VARCHAR(128) NOT NULL,
    attempt_ordinal       INTEGER      NOT NULL,
    started_at            TIMESTAMPTZ  NOT NULL,
    finished_at           TIMESTAMPTZ  NULL,
    duration_ms           BIGINT       NULL,
    outcome               VARCHAR(16)  NULL,
    configuration_version VARCHAR(64)  NOT NULL,
    CONSTRAINT pk_dispatch_attempt PRIMARY KEY (attempt_id),
    CONSTRAINT fk_dispatch_attempt_task
        FOREIGN KEY (task_identity) REFERENCES dispatch_task (task_identity),
    CONSTRAINT fk_dispatch_attempt_configuration
        FOREIGN KEY (configuration_version) REFERENCES configuration_window (configuration_version),
    CONSTRAINT uq_dispatch_attempt_ordinal UNIQUE (task_identity, attempt_ordinal),
    CONSTRAINT ck_dispatch_attempt_ordinal CHECK (attempt_ordinal >= 1),
    CONSTRAINT ck_dispatch_attempt_outcome
        CHECK (outcome IS NULL OR outcome IN ('completed', 'failed')),
    CONSTRAINT ck_dispatch_attempt_duration CHECK (duration_ms IS NULL OR duration_ms >= 0),
    CONSTRAINT ck_dispatch_attempt_finished
        CHECK (finished_at IS NULL OR finished_at >= started_at),
    -- A terminal outcome must carry its duration; a running attempt must not.
    CONSTRAINT ck_dispatch_attempt_terminal_shape
        CHECK ((outcome IS NULL AND duration_ms IS NULL AND finished_at IS NULL)
            OR (outcome IS NOT NULL AND duration_ms IS NOT NULL AND finished_at IS NOT NULL))
);

CREATE INDEX ix_dispatch_attempt_task ON dispatch_attempt (task_identity);
CREATE INDEX ix_dispatch_attempt_configuration ON dispatch_attempt (configuration_version, started_at);

-- One row per arm of a Shadow A/B run. Both arms of a run share the same
-- correlation_id and the same input_reference, which is what makes the two
-- outcomes comparable evidence rather than two unrelated observations.
CREATE TABLE ab_run_arm (
    arm_id                BIGSERIAL    NOT NULL,
    correlation_id        VARCHAR(128) NOT NULL,
    arm                   VARCHAR(16)  NOT NULL,
    input_reference       VARCHAR(256) NOT NULL,
    worker_id             VARCHAR(128) NOT NULL,
    started_at            TIMESTAMPTZ  NOT NULL,
    finished_at           TIMESTAMPTZ  NULL,
    duration_ms           BIGINT       NULL,
    outcome               VARCHAR(16)  NULL,
    configuration_version VARCHAR(64)  NOT NULL,
    CONSTRAINT pk_ab_run_arm PRIMARY KEY (arm_id),
    CONSTRAINT fk_ab_run_arm_configuration
        FOREIGN KEY (configuration_version) REFERENCES configuration_window (configuration_version),
    CONSTRAINT uq_ab_run_arm UNIQUE (correlation_id, arm),
    CONSTRAINT ck_ab_run_arm_arm CHECK (arm IN ('control', 'treatment')),
    CONSTRAINT ck_ab_run_arm_outcome
        CHECK (outcome IS NULL OR outcome IN ('completed', 'failed')),
    CONSTRAINT ck_ab_run_arm_duration CHECK (duration_ms IS NULL OR duration_ms >= 0),
    CONSTRAINT ck_ab_run_arm_finished
        CHECK (finished_at IS NULL OR finished_at >= started_at),
    CONSTRAINT ck_ab_run_arm_terminal_shape
        CHECK ((outcome IS NULL AND duration_ms IS NULL AND finished_at IS NULL)
            OR (outcome IS NOT NULL AND duration_ms IS NOT NULL AND finished_at IS NOT NULL))
);

CREATE INDEX ix_ab_run_arm_correlation ON ab_run_arm (correlation_id);
CREATE INDEX ix_ab_run_arm_configuration ON ab_run_arm (configuration_version, started_at);
