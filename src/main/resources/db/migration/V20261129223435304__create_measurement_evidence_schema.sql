-- Measurement evidence baseline: pool dispatch attempts and Shadow A/B outcomes.
-- Reserved Flyway version supplied by the orchestrator; do not renumber.
-- Idempotent by construction: sibling branches may already define adjacent
-- evidence tables under the same reserved version.

CREATE TABLE IF NOT EXISTS pool_dispatch_attempt (
    attempt_id           BIGSERIAL    PRIMARY KEY,
    task_identity        VARCHAR(128) NOT NULL,
    attempt_number       INTEGER      NOT NULL,
    worker_id            VARCHAR(128) NOT NULL,
    duration_millis      BIGINT       NOT NULL,
    outcome              VARCHAR(32)  NOT NULL,
    config_version       VARCHAR(128) NOT NULL,
    task_input_ref       VARCHAR(256) NOT NULL,
    correlation_id       VARCHAR(128),
    recorded_at          TIMESTAMPTZ  NOT NULL DEFAULT now(),
    CONSTRAINT pool_dispatch_attempt_outcome_chk
        CHECK (outcome IN ('COMPLETED', 'FAILED', 'REQUEUED', 'CANCELLED')),
    CONSTRAINT pool_dispatch_attempt_duration_chk
        CHECK (duration_millis >= 0),
    CONSTRAINT pool_dispatch_attempt_number_chk
        CHECK (attempt_number >= 1),
    CONSTRAINT pool_dispatch_attempt_identity_uniq
        UNIQUE (task_identity, attempt_number)
);

CREATE INDEX IF NOT EXISTS pool_dispatch_attempt_task_identity_idx
    ON pool_dispatch_attempt (task_identity);

CREATE INDEX IF NOT EXISTS pool_dispatch_attempt_config_version_idx
    ON pool_dispatch_attempt (config_version, recorded_at);

CREATE INDEX IF NOT EXISTS pool_dispatch_attempt_correlation_idx
    ON pool_dispatch_attempt (correlation_id)
    WHERE correlation_id IS NOT NULL;

CREATE TABLE IF NOT EXISTS ab_arm_outcome (
    arm_outcome_id       BIGSERIAL    PRIMARY KEY,
    correlation_id       VARCHAR(128) NOT NULL,
    arm                  VARCHAR(16)  NOT NULL,
    task_identity        VARCHAR(128) NOT NULL,
    task_input_ref       VARCHAR(256) NOT NULL,
    worker_id            VARCHAR(128) NOT NULL,
    duration_millis      BIGINT       NOT NULL,
    outcome              VARCHAR(32)  NOT NULL,
    config_version       VARCHAR(128) NOT NULL,
    recorded_at          TIMESTAMPTZ  NOT NULL DEFAULT now(),
    CONSTRAINT ab_arm_outcome_arm_chk
        CHECK (arm IN ('A', 'B')),
    CONSTRAINT ab_arm_outcome_outcome_chk
        CHECK (outcome IN ('COMPLETED', 'FAILED', 'REQUEUED', 'CANCELLED')),
    CONSTRAINT ab_arm_outcome_duration_chk
        CHECK (duration_millis >= 0),
    CONSTRAINT ab_arm_outcome_pair_uniq
        UNIQUE (correlation_id, arm)
);

CREATE INDEX IF NOT EXISTS ab_arm_outcome_correlation_idx
    ON ab_arm_outcome (correlation_id);

CREATE INDEX IF NOT EXISTS ab_arm_outcome_config_version_idx
    ON ab_arm_outcome (config_version, recorded_at);
