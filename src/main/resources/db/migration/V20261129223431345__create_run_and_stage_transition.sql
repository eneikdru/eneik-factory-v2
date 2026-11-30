-- Run and stage-transition history: single authoritative record for resume,
-- diagnosis and stall detection.
-- Version reserved by the orchestrator; do not renumber.

CREATE TABLE IF NOT EXISTS orchestration_run (
    run_id            VARCHAR(64)  NOT NULL,
    status            VARCHAR(32)  NOT NULL,
    current_stage     VARCHAR(128),
    last_heartbeat_at TIMESTAMP WITH TIME ZONE,
    failure_reason    VARCHAR(512),
    created_at        TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at        TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    version           BIGINT       NOT NULL DEFAULT 0,
    CONSTRAINT pk_orchestration_run PRIMARY KEY (run_id),
    CONSTRAINT ck_orchestration_run_status
        CHECK (status IN ('PENDING', 'RUNNING', 'FAILED', 'COMPLETED', 'STALLED'))
);

CREATE TABLE IF NOT EXISTS stage_transition (
    transition_id   BIGINT       NOT NULL AUTO_INCREMENT,
    run_id          VARCHAR(64)  NOT NULL,
    stage           VARCHAR(128) NOT NULL,
    attempt         INTEGER      NOT NULL DEFAULT 1,
    outcome         VARCHAR(32)  NOT NULL,
    duration_millis BIGINT       NOT NULL,
    occurred_at     TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT pk_stage_transition PRIMARY KEY (transition_id),
    CONSTRAINT fk_stage_transition_run
        FOREIGN KEY (run_id) REFERENCES orchestration_run (run_id),
    CONSTRAINT ck_stage_transition_outcome
        CHECK (outcome IN ('SUCCEEDED', 'FAILED', 'SKIPPED', 'ABORTED')),
    CONSTRAINT ck_stage_transition_duration
        CHECK (duration_millis >= 0)
);

-- Resume reads the last successful stage for a run.
CREATE INDEX IF NOT EXISTS ix_stage_transition_run_outcome
    ON stage_transition (run_id, outcome, transition_id);

-- Stall detection scans runs by heartbeat age.
CREATE INDEX IF NOT EXISTS ix_orchestration_run_heartbeat
    ON orchestration_run (status, last_heartbeat_at);
