-- Evidence baseline: pool dispatch attempts and Shadow A/B arm outcomes.
-- Reserved version supplied by the orchestrator; single migration for this slice.
-- All statements are additive and idempotent so sibling branches at the same
-- reserved version cannot collide on object creation.

-- One task identity, many attempts: a requeued task after worker failure keeps
-- the same task_identity_id and gains a new attempt row.
CREATE TABLE IF NOT EXISTS evidence_task_identity (
    task_identity_id   VARCHAR(64)  NOT NULL,
    task_input_ref     VARCHAR(128) NOT NULL,
    created_at         TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT pk_evidence_task_identity PRIMARY KEY (task_identity_id)
);

-- Configuration version in force for a dispatch. A window is complete only
-- when closed_at is set; calibration must read only complete windows.
CREATE TABLE IF NOT EXISTS evidence_config_window (
    config_version     VARCHAR(64) NOT NULL,
    opened_at          TIMESTAMP   NOT NULL,
    closed_at          TIMESTAMP   NULL,
    CONSTRAINT pk_evidence_config_window PRIMARY KEY (config_version),
    CONSTRAINT ck_evidence_config_window_order
        CHECK (closed_at IS NULL OR closed_at >= opened_at)
);

-- A single dispatch attempt of a task on a worker.
CREATE TABLE IF NOT EXISTS evidence_dispatch_attempt (
    attempt_id         VARCHAR(64)  NOT NULL,
    task_identity_id   VARCHAR(64)  NOT NULL,
    worker_id          VARCHAR(64)  NOT NULL,
    attempt_no         INTEGER      NOT NULL,
    duration_ms        BIGINT       NOT NULL,
    outcome            VARCHAR(16)  NOT NULL,
    config_version     VARCHAR(64)  NOT NULL,
    started_at         TIMESTAMP    NOT NULL,
    finished_at        TIMESTAMP    NOT NULL,
    CONSTRAINT pk_evidence_dispatch_attempt PRIMARY KEY (attempt_id),
    CONSTRAINT fk_evidence_dispatch_attempt_task
        FOREIGN KEY (task_identity_id) REFERENCES evidence_task_identity (task_identity_id),
    CONSTRAINT fk_evidence_dispatch_attempt_config
        FOREIGN KEY (config_version) REFERENCES evidence_config_window (config_version),
    CONSTRAINT uq_evidence_dispatch_attempt_no
        UNIQUE (task_identity_id, attempt_no),
    CONSTRAINT ck_evidence_dispatch_attempt_duration CHECK (duration_ms >= 0),
    CONSTRAINT ck_evidence_dispatch_attempt_outcome
        CHECK (outcome IN ('SUCCESS', 'FAILURE', 'TIMEOUT', 'CANCELLED')),
    CONSTRAINT ck_evidence_dispatch_attempt_order CHECK (finished_at >= started_at)
);

CREATE INDEX IF NOT EXISTS ix_evidence_dispatch_attempt_config
    ON evidence_dispatch_attempt (config_version, finished_at);
CREATE INDEX IF NOT EXISTS ix_evidence_dispatch_attempt_worker
    ON evidence_dispatch_attempt (worker_id, finished_at);

-- Shadow A/B arm outcome. Both arms of one run share correlation_id and must
-- reference the identical task input reference.
CREATE TABLE IF NOT EXISTS evidence_ab_arm_outcome (
    arm_outcome_id     VARCHAR(64)  NOT NULL,
    correlation_id     VARCHAR(64)  NOT NULL,
    arm                VARCHAR(8)   NOT NULL,
    task_input_ref     VARCHAR(128) NOT NULL,
    attempt_id         VARCHAR(64)  NOT NULL,
    outcome            VARCHAR(16)  NOT NULL,
    duration_ms        BIGINT       NOT NULL,
    config_version     VARCHAR(64)  NOT NULL,
    recorded_at        TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT pk_evidence_ab_arm_outcome PRIMARY KEY (arm_outcome_id),
    CONSTRAINT fk_evidence_ab_arm_outcome_attempt
        FOREIGN KEY (attempt_id) REFERENCES evidence_dispatch_attempt (attempt_id),
    CONSTRAINT fk_evidence_ab_arm_outcome_config
        FOREIGN KEY (config_version) REFERENCES evidence_config_window (config_version),
    CONSTRAINT uq_evidence_ab_arm_outcome_arm UNIQUE (correlation_id, arm),
    CONSTRAINT ck_evidence_ab_arm_outcome_arm CHECK (arm IN ('A', 'B')),
    CONSTRAINT ck_evidence_ab_arm_outcome_outcome
        CHECK (outcome IN ('SUCCESS', 'FAILURE', 'TIMEOUT', 'CANCELLED')),
    CONSTRAINT ck_evidence_ab_arm_outcome_duration CHECK (duration_ms >= 0)
);

CREATE INDEX IF NOT EXISTS ix_evidence_ab_arm_outcome_correlation
    ON evidence_ab_arm_outcome (correlation_id);
CREATE INDEX IF NOT EXISTS ix_evidence_ab_arm_outcome_config
    ON evidence_ab_arm_outcome (config_version, recorded_at);

-- Calibration read model: only records whose configuration window is complete.
CREATE OR REPLACE VIEW evidence_calibration_dispatch AS
SELECT a.attempt_id,
       a.task_identity_id,
       a.worker_id,
       a.attempt_no,
       a.duration_ms,
       a.outcome,
       a.config_version,
       a.started_at,
       a.finished_at
FROM evidence_dispatch_attempt a
JOIN evidence_config_window w ON w.config_version = a.config_version
WHERE w.closed_at IS NOT NULL;

CREATE OR REPLACE VIEW evidence_calibration_ab_arm AS
SELECT o.arm_outcome_id,
       o.correlation_id,
       o.arm,
       o.task_input_ref,
       o.attempt_id,
       o.outcome,
       o.duration_ms,
       o.config_version,
       o.recorded_at
FROM evidence_ab_arm_outcome o
JOIN evidence_config_window w ON w.config_version = o.config_version
WHERE w.closed_at IS NOT NULL;
