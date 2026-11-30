-- Measurement evidence schema: pool dispatch attempts and Shadow A/B run outcomes.
-- BARCAN-TAG-08 evidence baseline. Additive-only, idempotent (IF NOT EXISTS).
-- Normalized to 3NF: configuration identity, task identity and attempt evidence
-- are separate relations. Every attempt carries the configuration version in
-- force so scoring and calibration operate on recorded evidence.

-- A configuration version in force. A window is usable as calibration evidence
-- only once closed_at is set (complete window).
CREATE TABLE IF NOT EXISTS evidence_configuration_window (
    config_version   VARCHAR(64)  NOT NULL,
    opened_at        TIMESTAMPTZ  NOT NULL,
    closed_at        TIMESTAMPTZ  NULL,
    CONSTRAINT pk_evidence_configuration_window PRIMARY KEY (config_version),
    CONSTRAINT ck_evidence_configuration_window_order
        CHECK (closed_at IS NULL OR closed_at >= opened_at)
);

-- Stable identity for a unit of dispatched work. A requeue after worker failure
-- reuses the same task_identity, so all attempts stay linked to one identity.
CREATE TABLE IF NOT EXISTS evidence_task_identity (
    task_identity    VARCHAR(128) NOT NULL,
    task_input_ref   VARCHAR(256) NOT NULL,
    created_at       TIMESTAMPTZ  NOT NULL,
    CONSTRAINT pk_evidence_task_identity PRIMARY KEY (task_identity)
);

-- One row per worker attempt at a task.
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

-- One Shadow A/B run. Both arms share the correlation id and the identical
-- task_input_ref, which is what makes the two outcomes comparable.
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

CREATE INDEX IF NOT EXISTS ix_evidence_ab_run_config
    ON evidence_ab_run (config_version);

-- One row per arm of a Shadow A/B run. Arm outcomes are terminal by contract:
-- REQUEUED is not a valid arm outcome.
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
