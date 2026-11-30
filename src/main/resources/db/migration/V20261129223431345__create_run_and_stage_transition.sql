-- Run and stage-transition history: one authoritative durable record of every
-- run lifecycle transition and every stage completion, so that resume,
-- diagnosis and stall detection all read from the same source of truth.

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
    CONSTRAINT ck_orchestration_run_status CHECK (
        status IN ('PENDING', 'RUNNING', 'COMPLETED', 'FAILED', 'STALLED')
    )
);

CREATE TABLE IF NOT EXISTS run_stage_transition (
    transition_id   BIGINT       NOT NULL AUTO_INCREMENT,
    run_id          VARCHAR(64)  NOT NULL,
    stage           VARCHAR(64)  NOT NULL,
    attempt         INTEGER      NOT NULL DEFAULT 1,
    outcome         VARCHAR(32)  NOT NULL,
    duration_millis BIGINT       NOT NULL DEFAULT 0,
    recorded_at     TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT pk_run_stage_transition PRIMARY KEY (transition_id),
    CONSTRAINT fk_run_stage_transition_run FOREIGN KEY (run_id)
        REFERENCES orchestration_run (run_id),
    CONSTRAINT uq_run_stage_transition_attempt UNIQUE (run_id, stage, attempt),
    CONSTRAINT ck_run_stage_transition_outcome CHECK (
        outcome IN ('SUCCEEDED', 'FAILED', 'SKIPPED', 'STALLED')
    ),
    CONSTRAINT ck_run_stage_transition_duration CHECK (duration_millis >= 0)
);

CREATE INDEX IF NOT EXISTS ix_run_stage_transition_run_recorded
    ON run_stage_transition (run_id, recorded_at);

CREATE INDEX IF NOT EXISTS ix_orchestration_run_status_heartbeat
    ON orchestration_run (status, last_heartbeat_at);
