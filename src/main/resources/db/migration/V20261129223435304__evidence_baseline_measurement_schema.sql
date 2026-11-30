-- Evidence baseline: pool dispatch telemetry and Shadow A/B run outcomes.
-- BARCAN-TAG-08: measurement storage for scoring and weight calibration.
-- Additive-only, idempotent migration. Version reserved by the orchestrator.
-- Every record carries the configuration version in force so calibration can
-- restrict itself to complete configuration windows.

-- A configuration version in force. A window is usable as calibration evidence
-- only once it is closed (closed_at IS NOT NULL).
CREATE TABLE IF NOT EXISTS evidence_configuration_window (
    config_version   VARCHAR(64)  NOT NULL,
    opened_at        TIMESTAMPTZ  NOT NULL,
    closed_at        TIMESTAMPTZ  NULL,
    CONSTRAINT pk_evidence_configuration_window PRIMARY KEY (config_version),
    CONSTRAINT ck_evidence_configuration_window_closed_after_opened
        CHECK (closed_at IS NULL OR closed_at >= opened_at)
);

-- Stable identity for a unit of dispatched work. A requeue after worker failure
-- reuses the same task_identity so all attempts stay linked to one task.
CREATE TABLE IF NOT EXISTS evidence_task_identity (
    task_identity    VARCHAR(128) NOT NULL,
    task_input_ref   VARCHAR(256) NOT NULL,
    created_at       TIMESTAMPTZ  NOT NULL DEFAULT now(),
    CONSTRAINT pk_evidence_task_identity PRIMARY KEY (task_identity),
    CONSTRAINT uq_evidence_task_identity_input_ref UNIQUE (task_input_ref)
);

-- One row per worker attempt at a task: worker id, duration, outcome and the
-- configuration version in force.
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
    correlation_id   VARCHAR(128) NULL,
    ab_arm           VARCHAR(16)  NULL,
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
    CONSTRAINT ck_evidence_dispatch_attempt_ab_arm
        CHECK (ab_arm IS NULL OR ab_arm IN ('CONTROL', 'TREATMENT')),
    CONSTRAINT uq_evidence_dispatch_attempt_task_attempt
        UNIQUE (task_identity, attempt_no)
);

CREATE INDEX IF NOT EXISTS ix_evidence_dispatch_attempt_task
    ON evidence_dispatch_attempt (task_identity);

CREATE INDEX IF NOT EXISTS ix_evidence_dispatch_attempt_correlation
    ON evidence_dispatch_attempt (correlation_id);

CREATE INDEX IF NOT EXISTS ix_evidence_dispatch_attempt_config_window
    ON evidence_dispatch_attempt (config_version, started_at);

-- One Shadow A/B run. Both arms of a run share the correlation id and the
-- identical task input reference, which is what makes the outcomes comparable.
CREATE TABLE IF NOT EXISTS evidence_ab_run (
    correlation_id   VARCHAR(128) NOT NULL,
    task_input_ref   VARCHAR(256) NOT NULL,
    config_version   VARCHAR(64)  NOT NULL,
    opened_at        TIMESTAMPTZ  NOT NULL,
    closed_at        TIMESTAMPTZ  NULL,
    CONSTRAINT pk_evidence_ab_run PRIMARY KEY (correlation_id),
    CONSTRAINT fk_evidence_ab_run_config
        FOREIGN KEY (config_version) REFERENCES evidence_configuration_window (config_version),
    CONSTRAINT ck_evidence_ab_run_closed_after_opened
        CHECK (closed_at IS NULL OR closed_at >= opened_at)
);

CREATE INDEX IF NOT EXISTS ix_evidence_ab_run_task_input_ref
    ON evidence_ab_run (task_input_ref);

CREATE INDEX IF NOT EXISTS ix_evidence_ab_run_config_window
    ON evidence_ab_run (config_version, opened_at);

-- One row per arm of a Shadow A/B run. Unique (correlation_id, arm) guarantees
-- both arms are stored under the same correlation id.
CREATE TABLE IF NOT EXISTS evidence_ab_arm_outcome (
    correlation_id   VARCHAR(128) NOT NULL,
    arm              VARCHAR(16)  NOT NULL,
    attempt_id       VARCHAR(128) NOT NULL,
    outcome          VARCHAR(16)  NOT NULL,
    recorded_at      TIMESTAMPTZ  NOT NULL DEFAULT now(),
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
