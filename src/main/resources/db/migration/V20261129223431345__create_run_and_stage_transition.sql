-- Run and stage-transition history for durable run persistence.
-- One authoritative history consumed by resume, diagnosis and stall detection.

CREATE TABLE IF NOT EXISTS orchestration_run (
    run_id            VARCHAR(64)  NOT NULL,
    status            VARCHAR(32)  NOT NULL,
    current_stage     VARCHAR(64),
    last_heartbeat_at TIMESTAMP WITH TIME ZONE,
    stall_reason      VARCHAR(255),
    version           BIGINT       NOT NULL DEFAULT 0,
    created_at        TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at        TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT pk_orchestration_run PRIMARY KEY (run_id),
    CONSTRAINT ck_orchestration_run_status
        CHECK (status IN ('PENDING', 'RUNNING', 'SUCCEEDED', 'FAILED', 'STALLED'))
);

CREATE TABLE IF NOT EXISTS stage_transition (
    transition_id   BIGINT       NOT NULL AUTO_INCREMENT,
    run_id          VARCHAR(64)  NOT NULL,
    stage           VARCHAR(64)  NOT NULL,
    outcome         VARCHAR(32)  NOT NULL,
    duration_millis BIGINT       NOT NULL,
    recorded_at     TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT pk_stage_transition PRIMARY KEY (transition_id),
    CONSTRAINT fk_stage_transition_run
        FOREIGN KEY (run_id) REFERENCES orchestration_run (run_id),
    CONSTRAINT ck_stage_transition_outcome
        CHECK (outcome IN ('SUCCEEDED', 'FAILED', 'SKIPPED')),
    CONSTRAINT ck_stage_transition_duration
        CHECK (duration_millis >= 0)
);

CREATE INDEX IF NOT EXISTS ix_stage_transition_run_recorded
    ON stage_transition (run_id, recorded_at);

-- Resume reads the last successful stage per run; this index makes that lookup
-- deterministic and cheap without scanning the full history.
CREATE INDEX IF NOT EXISTS ix_stage_transition_run_outcome
    ON stage_transition (run_id, outcome, recorded_at);
