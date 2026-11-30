-- Measurement evidence storage for pool dispatch and Shadow A/B runs.
-- Reserved Flyway version supplied by the orchestrator; do not renumber.

CREATE TABLE dispatch_attempt (
    id                    BIGSERIAL    PRIMARY KEY,
    task_identity         VARCHAR(128) NOT NULL,
    attempt_no            INTEGER      NOT NULL,
    correlation_id        VARCHAR(128) NOT NULL,
    worker_id             VARCHAR(128) NOT NULL,
    arm                   VARCHAR(16)  NOT NULL,
    task_input_ref        VARCHAR(256) NOT NULL,
    config_version        VARCHAR(64)  NOT NULL,
    outcome               VARCHAR(16)  NOT NULL,
    duration_ms           BIGINT       NOT NULL,
    started_at            TIMESTAMPTZ  NOT NULL,
    finished_at           TIMESTAMPTZ  NOT NULL,
    CONSTRAINT dispatch_attempt_outcome_chk
        CHECK (outcome IN ('succeeded', 'failed', 'cancelled')),
    CONSTRAINT dispatch_attempt_arm_chk
        CHECK (arm IN ('solo', 'shadow_a', 'shadow_b')),
    CONSTRAINT dispatch_attempt_duration_chk
        CHECK (duration_ms >= 0),
    CONSTRAINT dispatch_attempt_finished_after_started_chk
        CHECK (finished_at >= started_at),
    CONSTRAINT dispatch_attempt_task_attempt_uq
        UNIQUE (task_identity, attempt_no),
    CONSTRAINT dispatch_attempt_correlation_arm_uq
        UNIQUE (correlation_id, arm)
);

CREATE INDEX dispatch_attempt_config_version_idx
    ON dispatch_attempt (config_version, finished_at);

CREATE INDEX dispatch_attempt_task_identity_idx
    ON dispatch_attempt (task_identity);

CREATE TABLE ab_experiment (
    id                    BIGSERIAL    PRIMARY KEY,
    correlation_id        VARCHAR(128) NOT NULL,
    task_input_ref        VARCHAR(256) NOT NULL,
    config_version        VARCHAR(64)  NOT NULL,
    opened_at             TIMESTAMPTZ  NOT NULL,
    closed_at             TIMESTAMPTZ,
    CONSTRAINT ab_experiment_correlation_uq
        UNIQUE (correlation_id),
    CONSTRAINT ab_experiment_closed_after_opened_chk
        CHECK (closed_at IS NULL OR closed_at >= opened_at)
);

CREATE INDEX ab_experiment_config_version_idx
    ON ab_experiment (config_version, opened_at);
