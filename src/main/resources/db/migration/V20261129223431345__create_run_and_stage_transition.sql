-- Run and stage-transition history for the orchestration runtime.
-- One authoritative durable record per run and per stage transition, so that
-- resume, diagnosis and stall detection all read from the same history.

CREATE TABLE IF NOT EXISTS orchestration_run (
    run_id          VARCHAR(64)  NOT NULL,
    status          VARCHAR(32)  NOT NULL,
    current_stage   VARCHAR(64),
    version         BIGINT       NOT NULL DEFAULT 0,
    started_at      TIMESTAMP WITH TIME ZONE NOT NULL,
    updated_at      TIMESTAMP WITH TIME ZONE NOT NULL,
    last_heartbeat_at TIMESTAMP WITH TIME ZONE,
    failure_reason  VARCHAR(512),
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
    recorded_at     TIMESTAMP WITH TIME ZONE NOT NULL,
    CONSTRAINT pk_stage_transition PRIMARY KEY (transition_id),
    CONSTRAINT fk_stage_transition_run
        FOREIGN KEY (run_id) REFERENCES orchestration_run (run_id),
    CONSTRAINT ck_stage_transition_outcome
        CHECK (outcome IN ('SUCCEEDED', 'FAILED', 'SKIPPED'))
);

CREATE INDEX IF NOT EXISTS ix_stage_transition_run_recorded
    ON stage_transition (run_id, recorded_at);

-- At most one successful transition per (run, stage): a resumed run can never
-- repeat a stage that already completed successfully.
CREATE UNIQUE INDEX IF NOT EXISTS ux_stage_transition_run_stage_success
    ON stage_transition (run_id, stage)
    WHERE outcome = 'SUCCEEDED';
