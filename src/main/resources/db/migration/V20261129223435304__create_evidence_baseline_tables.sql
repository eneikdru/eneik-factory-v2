-- Evidence baseline: pool dispatch attempts and Shadow A/B run outcomes.
-- Version reserved by the orchestrator; do not renumber.
-- Additive-only and idempotent: no destructive statements, no re-creation of
-- tables that already exist elsewhere in the migration history.
--
-- Every record carries the configuration version in force, so scoring and
-- weight calibration operate on recorded evidence rather than impressions.

-- A configuration version is only usable as calibration evidence once its
-- window is closed. An open window is still accumulating dispatches.
CREATE TABLE IF NOT EXISTS evidence_configuration_window (
    config_version   VARCHAR(64)  NOT NULL,
    opened_at        TIMESTAMPTZ  NOT NULL,
    closed_at        TIMESTAMPTZ  NULL,
    CONSTRAINT pk_evidence_configuration_window PRIMARY KEY (config_version),
    CONSTRAINT ck_evidence_configuration_window_order
        CHECK (closed_at IS NULL OR closed_at >= opened_at)
);

-- Stable identity for a unit of dispatched work. A requeue after worker
-- failure reuses the same task_identity, so every attempt stays linked to
-- one task identity.
CREATE TABLE IF NOT EXISTS evidence_task_identity (
    task_identity    VARCHAR(128) NOT NULL,
    task_input_ref   VARCHAR(256) NOT NULL,
    created_at       TIMESTAMPTZ  NOT NULL DEFAULT now(),
    CONSTRAINT pk_evidence_task_identity PRIMARY KEY (task_identity)
);

-- One row per worker attempt at a task: worker id, duration, outcome and the
-- configuration version in force.
CREATE TABLE IF NOT EXISTS evidence_dispatch_attempt (
    attempt_id       VARCHAR(128) NOT NULL,
    task_identity    VARCHAR(128) NOT NULL,
    worker_id        VARCHAR(128) NOT NULL,
    config_version   VARCHAR(64)  NOT NULL,
    attempt_no       INTEGER      NOT NULL,
    correlation_id   VARCHAR(128) NULL,
    started_at       TIMESTAMPTZ  NOT NULL,
    finished_at      TIMESTAMPTZ  NULL,
    duration_ms      BIGINT       NULL,
    outcome          VARCHAR(16)  NOT NULL,
    CONSTRAINT pk_evidence_dispatch_attempt PRIMARY KEY (attempt_id),
    CONSTRAINT fk_evidence_dispatch_attempt_task
        FOREIGN KEY (task_identity) REFERENCES evidence_task_identity (task_identity),
    CONSTRAINT fk_evidence_dispatch_attempt_config
        FOREIGN KEY (config_version) REFERENCES evidence_configuration_window (config_version),
    CONSTRAINT ck_evidence_dispatch_attempt_outcome
        CHECK (outcome IN ('SUCCEEDED', 'FAILED', 'REQUEUED', 'CANCELLED')),
    CONSTRAINT ck_evidence_dispatch_attempt_attempt_no
        CHECK (attempt_no >= 1),
    CONSTRAINT ck_evidence_dispatch_attempt_duration
        CHECK (duration_ms IS NULL OR duration_ms >= 0),
    CONSTRAINT ck_evidence_dispatch_attempt_finished_after_started
        CHECK (finished_at IS NULL OR finished_at >= started_at),
    CONSTRAINT uq_evidence_dispatch_attempt_task_attempt
        UNIQUE (task_identity, attempt_no)
);

CREATE INDEX IF NOT EXISTS ix_evidence_dispatch_attempt_task
    ON evidence_dispatch_attempt (task_identity);

CREATE INDEX IF NOT EXISTS ix_evidence_dispatch_attempt_correlation
    ON evidence_dispatch_attempt (correlation_id);

-- Calibration reads only complete configuration windows.
CREATE INDEX IF NOT EXISTS ix_evidence_dispatch_attempt_config_window
    ON evidence_dispatch_attempt (config_version, started_at);

-- A Shadow A/B run: both arms share one correlation id and the identical
-- task input reference, which is what makes the two outcomes comparable.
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

-- One row per arm of a run. The unique key on (correlation_id, arm) guarantees
-- exactly one stored outcome per arm under the shared correlation id.
CREATE TABLE IF NOT EXISTS evidence_ab_arm_outcome (
    correlation_id   VARCHAR(128) NOT NULL,
    arm              VARCHAR(16)  NOT NULL,
    attempt_id       VARCHAR(128) NOT NULL,
    outcome          VARCHAR(16)  NOT NULL,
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
