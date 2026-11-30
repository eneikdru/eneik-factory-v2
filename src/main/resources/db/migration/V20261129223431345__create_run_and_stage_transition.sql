-- Run persistence: authoritative run + stage-transition history.
-- BARCAN-TAG-08 slice: durable, atomic, CAS-guarded transition records.

CREATE TABLE run (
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

CREATE INDEX ix_run_status_heartbeat ON run (status, last_heartbeat);

CREATE TABLE run_stage_transition (
    id           BIGINT       NOT NULL AUTO_INCREMENT,
    run_id       VARCHAR(64)  NOT NULL,
    stage        VARCHAR(64)  NOT NULL,
    outcome      VARCHAR(32)  NOT NULL,
    duration_ms  BIGINT       NOT NULL,
    sequence_no  BIGINT       NOT NULL,
    recorded_at  TIMESTAMP    NOT NULL,
    CONSTRAINT pk_run_stage_transition PRIMARY KEY (id),
    CONSTRAINT fk_run_stage_transition_run FOREIGN KEY (run_id) REFERENCES run (id),
    CONSTRAINT uq_run_stage_transition_seq UNIQUE (run_id, sequence_no),
    CONSTRAINT ck_run_stage_transition_outcome CHECK (outcome IN ('SUCCEEDED', 'FAILED', 'SKIPPED'))
);

CREATE INDEX ix_run_stage_transition_run_stage ON run_stage_transition (run_id, stage);
