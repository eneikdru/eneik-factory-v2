-- Evidence baseline: pool dispatch telemetry and A/B run outcomes.
-- Additive-only migration. No destructive statements.

CREATE TABLE IF NOT EXISTS evidence_configuration_window (
    config_version   VARCHAR(64)  NOT NULL,
    opened_at        TIMESTAMPTZ  NOT NULL,
    closed_at        TIMESTAMPTZ  NULL,
    CONSTRAINT pk_evidence_configuration_window PRIMARY KEY (config_version),
    CONSTRAINT ck_evidence_configuration_window_closed_after_opened
        CHECK (closed_at IS NULL OR closed_at >= opened_at)
);

CREATE TABLE IF NOT EXISTS evidence_task_identity (
    task_identity    VARCHAR(128) NOT NULL,
    created_at       TIMESTAMPTZ  NOT NULL,
    CONSTRAINT pk_evidence_task_identity PRIMARY KEY (task_identity)
);

CREATE TABLE IF NOT EXISTS evidence_dispatch_attempt (
    attempt_id       VARCHAR(128) NOT NULL,
    task_identity    VARCHAR(128) NOT NULL,
    worker_id        VARCHAR(128) NOT NULL,
    config_version   VARCHAR(64)  NOT NULL,
    attempt_no       INTEGER      NOT NULL,
    started_at       TIMESTAMPTZ  NOT NULL,
    finished_at      TIMESTAMPTZ  NULL,
    duration_millis  BIGINT       NULL,
    outcome          VARCHAR(16)  NOT NULL,
    CONSTRAINT pk_evidence_dispatch_attempt PRIMARY KEY (attempt_id),
    CONSTRAINT fk_evidence_dispatch_attempt_task
        FOREIGN KEY (task_identity) REFERENCES evidence_task_identity (task_identity),
    CONSTRAINT fk_evidence_dispatch_attempt_config
        FOREIGN KEY (config_version) REFERENCES evidence_configuration_window (config_version),
    CONSTRAINT ck_evidence_dispatch_attempt_outcome
        CHECK (outcome IN ('SUCCEEDED', 'FAILED', 'REQUEUED')),
    CONSTRAINT ck_evidence_dispatch_attempt_attempt_no
        CHECK (attempt_no >= 1),
    CONSTRAINT ck_evidence_dispatch_attempt_duration
        CHECK (duration_millis IS NULL OR duration_millis >= 0),
    CONSTRAINT ck_evidence_dispatch_attempt_finished_after_started
        CHECK (finished_at IS NULL OR finished_at >= started_at),
    CONSTRAINT uq_evidence_dispatch_attempt_task_attempt
        UNIQUE (task_identity, attempt_no)
);

CREATE INDEX IF NOT EXISTS ix_evidence_dispatch_attempt_task
    ON evidence_dispatch_attempt (task_identity);

CREATE INDEX IF NOT EXISTS ix_evidence_dispatch_attempt_config
    ON evidence_dispatch_attempt (config_version);

CREATE TABLE IF NOT EXISTS evidence_ab_run (
    correlation_id       VARCHAR(128) NOT NULL,
    task_input_ref       VARCHAR(256) NOT NULL,
    config_version       VARCHAR(64)  NOT NULL,
    opened_at            TIMESTAMPTZ  NOT NULL,
    closed_at            TIMESTAMPTZ  NULL,
    CONSTRAINT pk_evidence_ab_run PRIMARY KEY (correlation_id),
    CONSTRAINT fk_evidence_ab_run_config
        FOREIGN KEY (config_version) REFERENCES evidence_configuration_window (config_version),
    CONSTRAINT ck_evidence_ab_run_closed_after_opened
        CHECK (closed_at IS NULL OR closed_at >= opened_at)
);

CREATE INDEX IF NOT EXISTS ix_evidence_ab_run_task_input_ref
    ON evidence_ab_run (task_input_ref);

CREATE TABLE IF NOT EXISTS evidence_ab_arm_outcome (
    correlation_id       VARCHAR(128) NOT NULL,
    arm                  VARCHAR(16)  NOT NULL,
    attempt_id           VARCHAR(128) NOT NULL,
    outcome              VARCHAR(16)  NOT NULL,
    CONSTRAINT pk_evidence_ab_arm_outcome PRIMARY KEY (correlation_id, arm),
    CONSTRAINT fk_evidence_ab_arm_outcome_run
        FOREIGN KEY (correlation_id) REFERENCES evidence_ab_run (correlation_id),
    CONSTRAINT fk_evidence_ab_arm_outcome_attempt
        FOREIGN KEY (attempt_id) REFERENCES evidence_dispatch_attempt (attempt_id),
    CONSTRAINT ck_evidence_ab_arm_outcome_arm
        CHECK (arm IN ('CONTROL', 'TREATMENT')),
    CONSTRAINT ck_evidence_ab_arm_outcome_outcome
        CHECK (outcome IN ('SUCCEEDED', 'FAILED'))
);

CREATE INDEX IF NOT EXISTS ix_evidence_ab_arm_outcome_attempt
    ON evidence_ab_arm_outcome (attempt_id);
