-- Run and stage-transition history: single authoritative record for resume,
-- diagnosis and stall detection.
-- Version reserved by the orchestrator: V20261129223431345.

CREATE TABLE IF NOT EXISTS orchestration_run (
    run_id            VARCHAR(64)  NOT NULL,
    status            VARCHAR(32)  NOT NULL,
    current_stage     VARCHAR(64),
    last_heartbeat_at TIMESTAMP WITH TIME ZONE,
    stall_reason      VARCHAR(255),
    created_at        TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at        TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    version           BIGINT       NOT NULL DEFAULT 0,
    CONSTRAINT pk_orchestration_run PRIMARY KEY (run_id),
    CONSTRAINT ck_orchestration_run_status
        CHECK (status IN ('PENDING', 'RUNNING', 'COMPLETED', 'FAILED', 'STALLED'))
);

CREATE TABLE IF NOT EXISTS stage_transition (
    transition_id   BIGINT       NOT NULL AUTO_INCREMENT,
    run_id          VARCHAR(64)  NOT NULL,
    stage           VARCHAR(64)  NOT NULL,
    outcome         VARCHAR(32)  NOT NULL,
    duration_millis BIGINT       NOT NULL,
    sequence_no     BIGINT       NOT NULL,
    recorded_at     TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT pk_stage_transition PRIMARY KEY (transition_id),
    CONSTRAINT fk_stage_transition_run
        FOREIGN KEY (run_id) REFERENCES orchestration_run (run_id),
    CONSTRAINT ck_stage_transition_outcome
        CHECK (outcome IN ('SUCCEEDED', 'FAILED', 'SKIPPED')),
    CONSTRAINT ck_stage_transition_duration
        CHECK (duration_millis >= 0),
    CONSTRAINT uq_stage_transition_run_sequence UNIQUE (run_id, sequence_no)
);

CREATE INDEX IF NOT EXISTS ix_stage_transition_run_stage
    ON stage_transition (run_id, stage);

CREATE INDEX IF NOT EXISTS ix_orchestration_run_heartbeat
    ON orchestration_run (last_heartbeat_at);
