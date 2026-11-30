-- Run and stage-transition history: single authoritative record for resume,
-- diagnosis and stall detection.

CREATE TABLE run_history (
    run_id          VARCHAR(64)  NOT NULL,
    status          VARCHAR(32)  NOT NULL,
    current_stage   VARCHAR(128),
    last_heartbeat  TIMESTAMP    NOT NULL,
    stall_reason    VARCHAR(256),
    version         BIGINT       NOT NULL DEFAULT 0,
    created_at      TIMESTAMP    NOT NULL,
    updated_at      TIMESTAMP    NOT NULL,
    CONSTRAINT pk_run_history PRIMARY KEY (run_id),
    CONSTRAINT ck_run_history_status CHECK (status IN ('RUNNING', 'COMPLETED', 'FAILED', 'STALLED'))
);

CREATE TABLE stage_transition (
    transition_id   BIGINT       NOT NULL,
    run_id          VARCHAR(64)  NOT NULL,
    stage           VARCHAR(128) NOT NULL,
    attempt         INTEGER      NOT NULL DEFAULT 1,
    outcome         VARCHAR(32)  NOT NULL,
    duration_ms     BIGINT       NOT NULL,
    recorded_at     TIMESTAMP    NOT NULL,
    CONSTRAINT pk_stage_transition PRIMARY KEY (transition_id),
    CONSTRAINT fk_stage_transition_run FOREIGN KEY (run_id) REFERENCES run_history (run_id),
    CONSTRAINT uq_stage_transition_attempt UNIQUE (run_id, stage, attempt),
    CONSTRAINT ck_stage_transition_outcome CHECK (outcome IN ('SUCCEEDED', 'FAILED', 'SKIPPED')),
    CONSTRAINT ck_stage_transition_duration CHECK (duration_ms >= 0)
);

CREATE INDEX ix_stage_transition_run_recorded
    ON stage_transition (run_id, recorded_at);

CREATE INDEX ix_run_history_heartbeat
    ON run_history (last_heartbeat);
