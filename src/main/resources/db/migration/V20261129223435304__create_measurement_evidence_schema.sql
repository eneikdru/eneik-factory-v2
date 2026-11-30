-- Measurement evidence baseline: pool dispatch attempts and Shadow A/B arm outcomes.
-- Reserved Flyway version V20261129223435304 (orchestrator-assigned, unique by construction).
-- Normalized to 3NF: one row per dispatch attempt, one row per A/B arm outcome.

CREATE TABLE IF NOT EXISTS pool_dispatch_attempt (
    attempt_id              UUID            NOT NULL,
    task_identity           UUID            NOT NULL,
    attempt_ordinal         INTEGER         NOT NULL,
    worker_id               VARCHAR(128)    NOT NULL,
    configuration_version   VARCHAR(64)     NOT NULL,
    configuration_window_id UUID            NOT NULL,
    task_input_ref          VARCHAR(512)    NOT NULL,
    started_at              TIMESTAMPTZ     NOT NULL,
    finished_at             TIMESTAMPTZ     NULL,
    duration_millis         BIGINT          NULL,
    outcome                 VARCHAR(16)     NOT NULL,
    failure_reason          VARCHAR(1024)   NULL,
    correlation_id          UUID            NULL,
    CONSTRAINT pk_pool_dispatch_attempt PRIMARY KEY (attempt_id),
    CONSTRAINT uq_pool_dispatch_attempt_ordinal UNIQUE (task_identity, attempt_ordinal),
    CONSTRAINT ck_pool_dispatch_attempt_ordinal_positive CHECK (attempt_ordinal >= 1),
    CONSTRAINT ck_pool_dispatch_attempt_outcome CHECK (outcome IN ('SUCCEEDED', 'FAILED', 'ABANDONED')),
    CONSTRAINT ck_pool_dispatch_attempt_duration CHECK (duration_millis IS NULL OR duration_millis >= 0),
    CONSTRAINT ck_pool_dispatch_attempt_finished CHECK (
        (outcome = 'SUCCEEDED' AND finished_at IS NOT NULL AND duration_millis IS NOT NULL)
        OR (outcome <> 'SUCCEEDED')
    )
);

CREATE INDEX IF NOT EXISTS ix_pool_dispatch_attempt_task_identity
    ON pool_dispatch_attempt (task_identity, attempt_ordinal);

CREATE INDEX IF NOT EXISTS ix_pool_dispatch_attempt_config_window
    ON pool_dispatch_attempt (configuration_window_id, started_at);

CREATE INDEX IF NOT EXISTS ix_pool_dispatch_attempt_correlation
    ON pool_dispatch_attempt (correlation_id)
    WHERE correlation_id IS NOT NULL;

CREATE TABLE IF NOT EXISTS ab_arm_outcome (
    arm_outcome_id          UUID            NOT NULL,
    correlation_id          UUID            NOT NULL,
    arm                     VARCHAR(8)      NOT NULL,
    task_identity           UUID            NOT NULL,
    task_input_ref          VARCHAR(512)    NOT NULL,
    worker_id               VARCHAR(128)    NOT NULL,
    configuration_version   VARCHAR(64)     NOT NULL,
    configuration_window_id UUID            NOT NULL,
    started_at              TIMESTAMPTZ     NOT NULL,
    finished_at             TIMESTAMPTZ     NULL,
    duration_millis         BIGINT          NULL,
    outcome                 VARCHAR(16)     NOT NULL,
    score                   DOUBLE PRECISION NULL,
    CONSTRAINT pk_ab_arm_outcome PRIMARY KEY (arm_outcome_id),
    CONSTRAINT uq_ab_arm_outcome_arm UNIQUE (correlation_id, arm),
    CONSTRAINT ck_ab_arm_outcome_arm CHECK (arm IN ('A', 'B')),
    CONSTRAINT ck_ab_arm_outcome_outcome CHECK (outcome IN ('SUCCEEDED', 'FAILED', 'ABANDONED')),
    CONSTRAINT ck_ab_arm_outcome_duration CHECK (duration_millis IS NULL OR duration_millis >= 0),
    CONSTRAINT ck_ab_arm_outcome_score CHECK (score IS NULL OR (score >= 0.0 AND score <= 1.0))
);

CREATE INDEX IF NOT EXISTS ix_ab_arm_outcome_correlation
    ON ab_arm_outcome (correlation_id);

CREATE INDEX IF NOT EXISTS ix_ab_arm_outcome_config_window
    ON ab_arm_outcome (configuration_window_id, started_at);

CREATE INDEX IF NOT EXISTS ix_ab_arm_outcome_task_identity
    ON ab_arm_outcome (task_identity);
