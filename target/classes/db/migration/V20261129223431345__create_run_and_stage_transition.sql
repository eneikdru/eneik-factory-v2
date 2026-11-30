-- Run and stage-transition persistence for the autonomous production system.
-- Reserved Flyway version supplied by the orchestrator; do not renumber.

CREATE TABLE IF NOT EXISTS run (
    id              VARCHAR(64)  NOT NULL,
    status          VARCHAR(32)  NOT NULL,
    current_stage   VARCHAR(64),
    last_heartbeat  TIMESTAMP    NOT NULL,
    failure_reason  VARCHAR(512),
    version         BIGINT       NOT NULL DEFAULT 0,
    created_at      TIMESTAMP    NOT NULL,
    updated_at      TIMESTAMP    NOT NULL,
    CONSTRAINT pk_run PRIMARY KEY (id),
    CONSTRAINT ck_run_status CHECK (status IN ('RUNNING', 'COMPLETED', 'FAILED', 'STALLED'))
);

CREATE TABLE IF NOT EXISTS run_stage_transition (
    id           BIGINT       NOT NULL AUTO_INCREMENT,
    run_id       VARCHAR(64)  NOT NULL,
    stage        VARCHAR(64)  NOT NULL,
    attempt      INT          NOT NULL DEFAULT 1,
    outcome      VARCHAR(32)  NOT NULL,
    duration_ms  BIGINT       NOT NULL,
    recorded_at  TIMESTAMP    NOT NULL,
    CONSTRAINT pk_run_stage_transition PRIMARY KEY (id),
    CONSTRAINT fk_run_stage_transition_run FOREIGN KEY (run_id) REFERENCES run (id),
    CONSTRAINT uq_run_stage_transition_stage UNIQUE (run_id, stage, attempt),
    CONSTRAINT ck_run_stage_transition_outcome CHECK (outcome IN ('SUCCEEDED', 'FAILED', 'SKIPPED'))
);

CREATE INDEX IF NOT EXISTS ix_run_stage_transition_run_recorded
    ON run_stage_transition (run_id, recorded_at);

CREATE INDEX IF NOT EXISTS ix_run_status_heartbeat
    ON run (status, last_heartbeat);
