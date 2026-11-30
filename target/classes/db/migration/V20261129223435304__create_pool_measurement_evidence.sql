-- Measurement storage for pool dispatch telemetry and Shadow A/B evidence.
-- BARCAN-TAG-08: schema is the proof of data correctness; all constraints are
-- enforced at storage level so no application path can persist incoherent evidence.

CREATE TABLE configuration_window (
    configuration_version VARCHAR(64) PRIMARY KEY,
    opened_at             TIMESTAMPTZ NOT NULL,
    closed_at             TIMESTAMPTZ NULL,
    CONSTRAINT configuration_window_closed_after_opened
        CHECK (closed_at IS NULL OR closed_at >= opened_at)
);

CREATE TABLE task_identity (
    task_identity_id VARCHAR(64) PRIMARY KEY,
    created_at       TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE TABLE dispatch_attempt (
    attempt_id            BIGSERIAL PRIMARY KEY,
    task_identity_id      VARCHAR(64) NOT NULL
        REFERENCES task_identity (task_identity_id),
    worker_id             VARCHAR(128) NOT NULL,
    attempt_ordinal       INTEGER NOT NULL,
    started_at            TIMESTAMPTZ NOT NULL,
    finished_at           TIMESTAMPTZ NULL,
    duration_ms           BIGINT NULL,
    outcome               VARCHAR(16) NULL,
    configuration_version VARCHAR(64) NOT NULL
        REFERENCES configuration_window (configuration_version),
    CONSTRAINT dispatch_attempt_outcome_domain
        CHECK (outcome IS NULL OR outcome IN ('completed', 'failed', 'cancelled')),
    CONSTRAINT dispatch_attempt_ordinal_positive
        CHECK (attempt_ordinal >= 1),
    CONSTRAINT dispatch_attempt_duration_non_negative
        CHECK (duration_ms IS NULL OR duration_ms >= 0),
    CONSTRAINT dispatch_attempt_finished_after_started
        CHECK (finished_at IS NULL OR finished_at >= started_at),
    CONSTRAINT dispatch_attempt_terminal_consistency
        CHECK (
            (outcome IS NULL AND finished_at IS NULL AND duration_ms IS NULL)
            OR (outcome IS NOT NULL AND finished_at IS NOT NULL AND duration_ms IS NOT NULL)
        ),
    CONSTRAINT dispatch_attempt_unique_ordinal
        UNIQUE (task_identity_id, attempt_ordinal)
);

CREATE INDEX dispatch_attempt_task_identity_idx
    ON dispatch_attempt (task_identity_id, attempt_ordinal);

CREATE INDEX dispatch_attempt_configuration_idx
    ON dispatch_attempt (configuration_version);

CREATE TABLE ab_run (
    ab_run_id             BIGSERIAL PRIMARY KEY,
    correlation_id        VARCHAR(64) NOT NULL,
    arm                   VARCHAR(16) NOT NULL,
    task_input_ref        VARCHAR(256) NOT NULL,
    task_identity_id      VARCHAR(64) NOT NULL
        REFERENCES task_identity (task_identity_id),
    attempt_id            BIGINT NULL
        REFERENCES dispatch_attempt (attempt_id),
    configuration_version VARCHAR(64) NOT NULL
        REFERENCES configuration_window (configuration_version),
    outcome               VARCHAR(16) NULL,
    recorded_at           TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT ab_run_arm_domain
        CHECK (arm IN ('control', 'treatment')),
    CONSTRAINT ab_run_outcome_domain
        CHECK (outcome IS NULL OR outcome IN ('completed', 'failed', 'cancelled')),
    CONSTRAINT ab_run_unique_arm_per_correlation
        UNIQUE (correlation_id, arm)
);

CREATE INDEX ab_run_correlation_idx ON ab_run (correlation_id);
CREATE INDEX ab_run_configuration_idx ON ab_run (configuration_version);
