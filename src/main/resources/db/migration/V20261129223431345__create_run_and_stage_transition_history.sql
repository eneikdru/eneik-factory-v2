-- Run and stage-transition history: one authoritative durable record for
-- resume, diagnosis and stall detection.
-- Version reserved by the orchestrator; do not renumber.

CREATE TABLE orchestration_run (
    run_id                VARCHAR(64)  NOT NULL,
    status                VARCHAR(32)  NOT NULL,
    last_successful_stage VARCHAR(128),
    heartbeat_at          TIMESTAMP    NOT NULL,
    stall_reason          VARCHAR(256),
    version               BIGINT       NOT NULL DEFAULT 0,
    created_at            TIMESTAMP    NOT NULL,
    updated_at            TIMESTAMP    NOT NULL,
    CONSTRAINT pk_orchestration_run PRIMARY KEY (run_id),
    CONSTRAINT ck_orchestration_run_status
        CHECK (status IN ('RUNNING', 'COMPLETED', 'FAILED', 'STALLED'))
);

CREATE TABLE stage_transition (
    transition_id  BIGINT       NOT NULL AUTO_INCREMENT,
    run_id         VARCHAR(64)  NOT NULL,
    stage          VARCHAR(128) NOT NULL,
    outcome        VARCHAR(32)  NOT NULL,
    duration_ms    BIGINT       NOT NULL,
    attempt        INT          NOT NULL,
    recorded_at    TIMESTAMP    NOT NULL,
    CONSTRAINT pk_stage_transition PRIMARY KEY (transition_id),
    CONSTRAINT fk_stage_transition_run
        FOREIGN KEY (run_id) REFERENCES orchestration_run (run_id),
    CONSTRAINT ck_stage_transition_outcome
        CHECK (outcome IN ('SUCCEEDED', 'FAILED', 'SKIPPED')),
    CONSTRAINT ck_stage_transition_duration
        CHECK (duration_ms >= 0),
    CONSTRAINT ck_stage_transition_attempt
        CHECK (attempt >= 1),
    CONSTRAINT uq_stage_transition_run_stage_attempt
        UNIQUE (run_id, stage, attempt)
);

CREATE INDEX ix_stage_transition_run_recorded
    ON stage_transition (run_id, recorded_at);

CREATE INDEX ix_orchestration_run_status_heartbeat
    ON orchestration_run (status, heartbeat_at);
