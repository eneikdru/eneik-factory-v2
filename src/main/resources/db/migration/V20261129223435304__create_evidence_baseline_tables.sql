-- Evidence baseline: pool dispatch attempts and Shadow A/B arm outcomes.
-- Reserved Flyway version V20261129223435304 (orchestrator-assigned, unique by construction).
-- BARCAN-TAG-08: measurement storage so scoring and calibration operate on evidence.

CREATE TABLE IF NOT EXISTS evidence_task_identity (
    task_id           VARCHAR(64)  NOT NULL,
    task_input_ref    VARCHAR(128) NOT NULL,
    created_at        TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT pk_evidence_task_identity PRIMARY KEY (task_id),
    CONSTRAINT uq_evidence_task_input_ref UNIQUE (task_input_ref)
);

CREATE TABLE IF NOT EXISTS evidence_configuration (
    config_version    VARCHAR(64)  NOT NULL,
    window_started_at TIMESTAMP    NOT NULL,
    window_closed_at  TIMESTAMP    NULL,
    created_at        TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT pk_evidence_configuration PRIMARY KEY (config_version),
    CONSTRAINT ck_evidence_configuration_window
        CHECK (window_closed_at IS NULL OR window_closed_at >= window_started_at)
);

CREATE TABLE IF NOT EXISTS evidence_dispatch_attempt (
    attempt_id        BIGINT       NOT NULL AUTO_INCREMENT,
    task_id           VARCHAR(64)  NOT NULL,
    worker_id         VARCHAR(64)  NOT NULL,
    duration_millis   BIGINT       NOT NULL,
    outcome           VARCHAR(16)  NOT NULL,
    config_version    VARCHAR(64)  NOT NULL,
    attempt_number    INT          NOT NULL,
    recorded_at       TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT pk_evidence_dispatch_attempt PRIMARY KEY (attempt_id),
    CONSTRAINT fk_evidence_dispatch_task
        FOREIGN KEY (task_id) REFERENCES evidence_task_identity (task_id),
    CONSTRAINT fk_evidence_dispatch_config
        FOREIGN KEY (config_version) REFERENCES evidence_configuration (config_version),
    CONSTRAINT uq_evidence_dispatch_task_attempt UNIQUE (task_id, attempt_number),
    CONSTRAINT ck_evidence_dispatch_duration CHECK (duration_millis >= 0),
    CONSTRAINT ck_evidence_dispatch_attempt_number CHECK (attempt_number >= 1),
    CONSTRAINT ck_evidence_dispatch_outcome
        CHECK (outcome IN ('COMPLETED', 'FAILED', 'REQUEUED'))
);

CREATE INDEX IF NOT EXISTS ix_evidence_dispatch_config
    ON evidence_dispatch_attempt (config_version, recorded_at);
CREATE INDEX IF NOT EXISTS ix_evidence_dispatch_worker
    ON evidence_dispatch_attempt (worker_id, recorded_at);

CREATE TABLE IF NOT EXISTS evidence_ab_arm_outcome (
    arm_outcome_id    BIGINT       NOT NULL AUTO_INCREMENT,
    correlation_id    VARCHAR(64)  NOT NULL,
    arm               VARCHAR(8)   NOT NULL,
    task_id           VARCHAR(64)  NOT NULL,
    task_input_ref    VARCHAR(128) NOT NULL,
    worker_id         VARCHAR(64)  NOT NULL,
    duration_millis   BIGINT       NOT NULL,
    outcome           VARCHAR(16)  NOT NULL,
    config_version    VARCHAR(64)  NOT NULL,
    recorded_at       TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT pk_evidence_ab_arm_outcome PRIMARY KEY (arm_outcome_id),
    CONSTRAINT fk_evidence_ab_task
        FOREIGN KEY (task_id) REFERENCES evidence_task_identity (task_id),
    CONSTRAINT fk_evidence_ab_config
        FOREIGN KEY (config_version) REFERENCES evidence_configuration (config_version),
    CONSTRAINT uq_evidence_ab_correlation_arm UNIQUE (correlation_id, arm),
    CONSTRAINT ck_evidence_ab_arm CHECK (arm IN ('A', 'B')),
    CONSTRAINT ck_evidence_ab_duration CHECK (duration_millis >= 0),
    CONSTRAINT ck_evidence_ab_outcome
        CHECK (outcome IN ('COMPLETED', 'FAILED'))
);

CREATE INDEX IF NOT EXISTS ix_evidence_ab_correlation
    ON evidence_ab_arm_outcome (correlation_id);
CREATE INDEX IF NOT EXISTS ix_evidence_ab_config
    ON evidence_ab_arm_outcome (config_version, recorded_at);

-- Calibration reads only records from a complete configuration window.
CREATE VIEW IF NOT EXISTS evidence_complete_window_dispatch AS
SELECT d.attempt_id,
       d.task_id,
       d.worker_id,
       d.duration_millis,
       d.outcome,
       d.config_version,
       d.attempt_number,
       d.recorded_at
FROM evidence_dispatch_attempt d
JOIN evidence_configuration c ON c.config_version = d.config_version
WHERE c.window_closed_at IS NOT NULL
  AND d.recorded_at >= c.window_started_at
  AND d.recorded_at <= c.window_closed_at;
