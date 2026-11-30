-- Run and stage-transition history: single authoritative record for resume,
-- diagnosis and stall detection.
-- Idempotent by construction (IF NOT EXISTS) so it is safe against sibling
-- branches that reserved the same orchestrator-assigned version.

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
    CONSTRAINT ck_orchestration_run_status CHECK (
        status IN ('PENDING', 'RUNNING', 'SUCCEEDED', 'FAILED', 'STALLED', 'CANCELLED')
    )
);

CREATE TABLE IF NOT EXISTS stage_transition (
    transition_id  BIGINT       NOT NULL AUTO_INCREMENT,
    run_id         VARCHAR(64)  NOT NULL,
    stage          VARCHAR(128) NOT NULL,
    attempt        INT          NOT NULL,
    outcome        VARCHAR(32)  NOT NULL,
    duration_ms    BIGINT       NOT NULL,
    recorded_at    TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT pk_stage_transition PRIMARY KEY (transition_id),
    CONSTRAINT fk_stage_transition_run FOREIGN KEY (run_id)
        REFERENCES orchestration_run (run_id) ON DELETE CASCADE,
    CONSTRAINT uq_stage_transition_run_stage_attempt UNIQUE (run_id, stage, attempt),
    CONSTRAINT ck_stage_transition_outcome CHECK (
        outcome IN ('SUCCEEDED', 'FAILED', 'SKIPPED', 'STALLED')
    ),
    CONSTRAINT ck_stage_transition_duration CHECK (duration_ms >= 0)
);

CREATE INDEX IF NOT EXISTS ix_stage_transition_run_recorded
    ON stage_transition (run_id, recorded_at);

CREATE INDEX IF NOT EXISTS ix_orchestration_run_heartbeat
    ON orchestration_run (last_heartbeat_at);
