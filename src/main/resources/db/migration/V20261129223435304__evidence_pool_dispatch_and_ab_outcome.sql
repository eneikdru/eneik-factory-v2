-- Evidence baseline: pool dispatch telemetry and Shadow A/B run outcomes.
-- Additive-only migration. No destructive statements.
--
-- Every pool dispatch and every Shadow A/B arm outcome is stored together with the
-- configuration version in force, so scoring and calibration operate on recorded
-- evidence rather than impressions.

CREATE TABLE IF NOT EXISTS evidence_configuration_window (
    configuration_version VARCHAR(64)  NOT NULL,
    opened_at             TIMESTAMPTZ  NOT NULL,
    closed_at             TIMESTAMPTZ  NULL,
    CONSTRAINT pk_evidence_configuration_window PRIMARY KEY (configuration_version),
    CONSTRAINT ck_evidence_configuration_window_closed_after_opened
        CHECK (closed_at IS NULL OR closed_at >= opened_at)
);

CREATE TABLE IF NOT EXISTS evidence_task_identity (
    task_identity         VARCHAR(128) NOT NULL,
    task_input_ref        VARCHAR(256) NOT NULL,
    created_at            TIMESTAMPTZ  NOT NULL DEFAULT now(),
    CONSTRAINT pk_evidence_task_identity PRIMARY KEY (task_identity)
);

CREATE TABLE IF NOT EXISTS pool_dispatch_evidence (
    attempt_id            VARCHAR(128) NOT NULL,
    task_identity         VARCHAR(128) NOT NULL,
    worker_id             VARCHAR(128) NOT NULL,
    configuration_version VARCHAR(64)  NOT NULL,
    attempt_no            INTEGER      NOT NULL,
    correlation_id        VARCHAR(128) NOT NULL,
    ab_arm                VARCHAR(16)  NULL,
    started_at            TIMESTAMPTZ  NOT NULL,
    finished_at           TIMESTAMPTZ  NULL,
    duration_ms           BIGINT       NULL,
    outcome               VARCHAR(16)  NOT NULL DEFAULT 'PENDING',
    CONSTRAINT pk_pool_dispatch_evidence PRIMARY KEY (attempt_id),
    CONSTRAINT fk_pool_dispatch_evidence_task
        FOREIGN KEY (task_identity) REFERENCES evidence_task_identity (task_identity),
    CONSTRAINT fk_pool_dispatch_evidence_config
        FOREIGN KEY (configuration_version) REFERENCES evidence_configuration_window (configuration_version),
    CONSTRAINT uq_pool_dispatch_evidence_task_attempt UNIQUE (task_identity, attempt_no),
    CONSTRAINT ck_pool_dispatch_evidence_attempt_no CHECK (attempt_no >= 1),
    CONSTRAINT ck_pool_dispatch_evidence_outcome
        CHECK (outcome IN ('PENDING', 'SUCCEEDED', 'FAILED', 'REQUEUED', 'CANCELLED')),
    CONSTRAINT ck_pool_dispatch_evidence_arm
        CHECK (ab_arm IS NULL OR ab_arm IN ('CONTROL', 'TREATMENT')),
    CONSTRAINT ck_pool_dispatch_evidence_duration
        CHECK (duration_ms IS NULL OR duration_ms >= 0),
    CONSTRAINT ck_pool_dispatch_evidence_finished_after_started
        CHECK (finished_at IS NULL OR finished_at >= started_at)
);

CREATE INDEX IF NOT EXISTS ix_pool_dispatch_config_window
    ON pool_dispatch_evidence (configuration_version);

CREATE INDEX IF NOT EXISTS ix_pool_dispatch_task_identity
    ON pool_dispatch_evidence (task_identity);

CREATE INDEX IF NOT EXISTS ix_pool_dispatch_correlation
    ON pool_dispatch_evidence (correlation_id);

CREATE TABLE IF NOT EXISTS ab_run_outcome (
    correlation_id        VARCHAR(128) NOT NULL,
    arm                   VARCHAR(16)  NOT NULL,
    attempt_id            VARCHAR(128) NOT NULL,
    task_input_ref        VARCHAR(256) NOT NULL,
    configuration_version VARCHAR(64)  NOT NULL,
    outcome               VARCHAR(16)  NOT NULL,
    recorded_at           TIMESTAMPTZ  NOT NULL DEFAULT now(),
    CONSTRAINT pk_ab_run_outcome PRIMARY KEY (correlation_id, arm),
    CONSTRAINT fk_ab_run_outcome_attempt
        FOREIGN KEY (attempt_id) REFERENCES pool_dispatch_evidence (attempt_id),
    CONSTRAINT fk_ab_run_outcome_config
        FOREIGN KEY (configuration_version) REFERENCES evidence_configuration_window (configuration_version),
    CONSTRAINT ck_ab_run_outcome_arm
        CHECK (arm IN ('CONTROL', 'TREATMENT')),
    CONSTRAINT ck_ab_run_outcome_outcome
        CHECK (outcome IN ('SUCCEEDED', 'FAILED'))
);

CREATE INDEX IF NOT EXISTS ix_ab_run_config_window
    ON ab_run_outcome (configuration_version);

CREATE INDEX IF NOT EXISTS ix_ab_run_task_input_ref
    ON ab_run_outcome (task_input_ref);

CREATE INDEX IF NOT EXISTS ix_ab_run_attempt
    ON ab_run_outcome (attempt_id);
