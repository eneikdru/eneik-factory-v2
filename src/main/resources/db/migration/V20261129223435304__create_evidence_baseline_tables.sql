-- Measurement evidence baseline: pool dispatch attempts and Shadow A/B outcomes.
-- Every record carries the configuration version in force so calibration can
-- restrict queries to a complete configuration window.

CREATE TABLE IF NOT EXISTS evidence_dispatch_attempt (
    id                   BIGSERIAL    PRIMARY KEY,
    task_key             VARCHAR(128) NOT NULL,
    attempt_no           INTEGER      NOT NULL,
    worker_id            VARCHAR(128) NOT NULL,
    duration_ms          BIGINT       NOT NULL,
    outcome              VARCHAR(32)  NOT NULL,
    configuration_version VARCHAR(64) NOT NULL,
    recorded_at          TIMESTAMPTZ  NOT NULL DEFAULT now(),
    CONSTRAINT uq_evidence_dispatch_attempt UNIQUE (task_key, attempt_no),
    CONSTRAINT ck_evidence_dispatch_attempt_no CHECK (attempt_no >= 1),
    CONSTRAINT ck_evidence_dispatch_duration CHECK (duration_ms >= 0),
    CONSTRAINT ck_evidence_dispatch_outcome CHECK (outcome IN ('COMPLETED', 'FAILED', 'REQUEUED'))
);

CREATE INDEX IF NOT EXISTS ix_evidence_dispatch_task_key
    ON evidence_dispatch_attempt (task_key);

CREATE INDEX IF NOT EXISTS ix_evidence_dispatch_config
    ON evidence_dispatch_attempt (configuration_version, recorded_at);

CREATE TABLE IF NOT EXISTS evidence_ab_outcome (
    id                   BIGSERIAL    PRIMARY KEY,
    correlation_id       VARCHAR(128) NOT NULL,
    arm                  VARCHAR(16)  NOT NULL,
    task_input_ref       VARCHAR(256) NOT NULL,
    task_key             VARCHAR(128) NOT NULL,
    worker_id            VARCHAR(128) NOT NULL,
    duration_ms          BIGINT       NOT NULL,
    outcome              VARCHAR(32)  NOT NULL,
    configuration_version VARCHAR(64) NOT NULL,
    recorded_at          TIMESTAMPTZ  NOT NULL DEFAULT now(),
    CONSTRAINT uq_evidence_ab_outcome UNIQUE (correlation_id, arm),
    CONSTRAINT ck_evidence_ab_arm CHECK (arm IN ('A', 'B')),
    CONSTRAINT ck_evidence_ab_duration CHECK (duration_ms >= 0),
    CONSTRAINT ck_evidence_ab_outcome CHECK (outcome IN ('COMPLETED', 'FAILED'))
);

CREATE INDEX IF NOT EXISTS ix_evidence_ab_correlation
    ON evidence_ab_outcome (correlation_id);

CREATE INDEX IF NOT EXISTS ix_evidence_ab_task_key
    ON evidence_ab_outcome (task_key);

CREATE INDEX IF NOT EXISTS ix_evidence_ab_config
    ON evidence_ab_outcome (configuration_version, recorded_at);
