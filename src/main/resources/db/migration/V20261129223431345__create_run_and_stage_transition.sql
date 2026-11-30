-- Run and stage-transition history: single authoritative record for resume,
-- diagnosis and stall detection.

CREATE TABLE IF NOT EXISTS orchestration_runs (
    run_id                VARCHAR(64)  NOT NULL,
    status                VARCHAR(32)  NOT NULL,
    current_stage         VARCHAR(64),
    last_successful_stage VARCHAR(64),
    version               BIGINT       NOT NULL DEFAULT 0,
    heartbeat_at          TIMESTAMP WITH TIME ZONE,
    stall_timeout_seconds BIGINT       NOT NULL DEFAULT 900,
    failure_reason        VARCHAR(512),
    created_at            TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at            TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT pk_orchestration_runs PRIMARY KEY (run_id),
    CONSTRAINT ck_orchestration_runs_status
        CHECK (status IN ('PENDING', 'RUNNING', 'COMPLETED', 'FAILED', 'STALLED')),
    CONSTRAINT ck_orchestration_runs_version CHECK (version >= 0),
    CONSTRAINT ck_orchestration_runs_stall_timeout CHECK (stall_timeout_seconds > 0)
);

CREATE TABLE IF NOT EXISTS stage_transitions (
    transition_id   BIGINT       NOT NULL AUTO_INCREMENT,
    run_id          VARCHAR(64)  NOT NULL,
    stage           VARCHAR(64)  NOT NULL,
    attempt         INTEGER      NOT NULL DEFAULT 1,
    outcome         VARCHAR(32)  NOT NULL,
    duration_millis BIGINT       NOT NULL,
    run_version     BIGINT       NOT NULL,
    recorded_at     TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT pk_stage_transitions PRIMARY KEY (transition_id),
    CONSTRAINT fk_stage_transitions_run
        FOREIGN KEY (run_id) REFERENCES orchestration_runs (run_id),
    CONSTRAINT ck_stage_transitions_outcome
        CHECK (outcome IN ('SUCCEEDED', 'FAILED', 'SKIPPED', 'STALLED')),
    CONSTRAINT ck_stage_transitions_attempt CHECK (attempt >= 1),
    CONSTRAINT ck_stage_transitions_duration CHECK (duration_millis >= 0),
    CONSTRAINT ck_stage_transitions_run_version CHECK (run_version >= 0),
    CONSTRAINT uq_stage_transitions_run_stage_attempt UNIQUE (run_id, stage, attempt)
);

CREATE INDEX IF NOT EXISTS ix_stage_transitions_run_recorded
    ON stage_transitions (run_id, recorded_at);

CREATE INDEX IF NOT EXISTS ix_stage_transitions_run_outcome
    ON stage_transitions (run_id, outcome);

CREATE INDEX IF NOT EXISTS ix_orchestration_runs_status_heartbeat
    ON orchestration_runs (status, heartbeat_at);
