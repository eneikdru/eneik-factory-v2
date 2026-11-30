-- Run and stage-transition history: one authoritative, durable record of every
-- run lifecycle transition and every stage completion, so that resume,
-- diagnosis and stall detection all read from the same history.

CREATE TABLE orchestration_run (
    run_id            VARCHAR(64)  NOT NULL,
    status            VARCHAR(32)  NOT NULL,
    current_stage     VARCHAR(128),
    last_success_stage VARCHAR(128),
    stall_reason      VARCHAR(512),
    version           BIGINT       NOT NULL DEFAULT 0,
    started_at        TIMESTAMP    NOT NULL,
    updated_at        TIMESTAMP    NOT NULL,
    heartbeat_at      TIMESTAMP,
    CONSTRAINT pk_orchestration_run PRIMARY KEY (run_id),
    CONSTRAINT ck_orchestration_run_status
        CHECK (status IN ('PENDING', 'RUNNING', 'STALLED', 'FAILED', 'COMPLETED')),
    CONSTRAINT ck_orchestration_run_version CHECK (version >= 0)
);

CREATE TABLE stage_transition (
    transition_id     BIGINT       NOT NULL AUTO_INCREMENT,
    run_id            VARCHAR(64)  NOT NULL,
    stage             VARCHAR(128) NOT NULL,
    attempt           INT          NOT NULL,
    outcome           VARCHAR(32)  NOT NULL,
    duration_millis   BIGINT       NOT NULL,
    recorded_at       TIMESTAMP    NOT NULL,
    CONSTRAINT pk_stage_transition PRIMARY KEY (transition_id),
    CONSTRAINT fk_stage_transition_run
        FOREIGN KEY (run_id) REFERENCES orchestration_run (run_id),
    CONSTRAINT uq_stage_transition_run_stage_attempt
        UNIQUE (run_id, stage, attempt),
    CONSTRAINT ck_stage_transition_outcome
        CHECK (outcome IN ('SUCCEEDED', 'FAILED', 'SKIPPED', 'STALLED')),
    CONSTRAINT ck_stage_transition_attempt CHECK (attempt >= 1),
    CONSTRAINT ck_stage_transition_duration CHECK (duration_millis >= 0)
);

CREATE INDEX ix_stage_transition_run_recorded
    ON stage_transition (run_id, recorded_at);

CREATE INDEX ix_orchestration_run_status_heartbeat
    ON orchestration_run (status, heartbeat_at);
