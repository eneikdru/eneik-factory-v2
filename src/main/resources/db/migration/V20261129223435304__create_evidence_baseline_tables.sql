-- Evidence baseline: pool dispatch telemetry and Shadow A/B run outcomes.
-- BARCAN-TAG-08. Additive-only migration; no destructive statements.
--
-- Normalized to 3NF: configuration identity, task identity and attempt
-- evidence are separate relations. Every attempt row carries the worker id,
-- duration, outcome and the configuration version in force, so scoring and
-- calibration operate on recorded evidence rather than impressions.

-- Immutable record of a configuration version in force.
-- A window is only usable as calibration evidence once it is complete.
CREATE TABLE IF NOT EXISTS evidence_configuration_window (
    config_version   VARCHAR(64)  NOT NULL,
    opened_at        TIMESTAMPTZ  NOT NULL,
    closed_at        TIMESTAMPTZ  NULL,
    CONSTRAINT pk_evidence_configuration_window PRIMARY KEY (config_version),
    CONSTRAINT ck_evidence_configuration_window_order
        CHECK (closed_at IS NULL OR closed_at >= opened_at)
);

-- Stable identity for a unit of dispatched work. A requeue after worker
-- failure reuses the same task_identity, so all attempts stay linked.
CREATE TABLE IF NOT EXISTS evidence_task_identity (
    task_identity    VARCHAR(128) NOT NULL,
    task_input_ref   VARCHAR(256) NOT NULL,
    created_at       TIMESTAMPTZ  NOT NULL DEFAULT now(),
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

-- Shadow A/B run header. Both arms of one run share the correlation id and
-- the identical task_input_ref, which is what makes the arms comparable.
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

-- One row per arm of a Shadow A/B run. The primary key (correlation_id, arm)
-- guarantees exactly one stored outcome per arm under a single correlation id.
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

-- Calibration read path: only rows from a complete configuration window are
-- eligible evidence. The partial index makes that filter cheap.
CREATE INDEX IF NOT EXISTS ix_evidence_dispatch_attempt_complete_window
    ON evidence_dispatch_attempt (config_version, started_at)
    WHERE finished_at IS NOT NULL;
