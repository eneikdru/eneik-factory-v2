-- Run and stage-transition history: one authoritative durable record per run
-- and per completed stage transition. Supports resume, diagnosis and stall
-- detection from a single source of truth.

CREATE TABLE orchestration_run (
    run_id              VARCHAR(64)  NOT NULL,
    status              VARCHAR(32)  NOT NULL,
    current_stage       VARCHAR(128),
    last_success_stage  VARCHAR(128),
    stall_reason        VARCHAR(256),
    version             BIGINT       NOT NULL DEFAULT 0,
    started_at          TIMESTAMPTZ  NOT NULL,
    updated_at          TIMESTAMPTZ  NOT NULL,
    last_heartbeat_at   TIMESTAMPTZ,
    CONSTRAINT pk_orchestration_run PRIMARY KEY (run_id),
    CONSTRAINT ck_orchestration_run_status CHECK (
        status IN ('PENDING', 'RUNNING', 'COMPLETED', 'FAILED', 'STALLED')
    )
);

CREATE INDEX ix_orchestration_run_status_heartbeat
    ON orchestration_run (status, last_heartbeat_at);

CREATE TABLE stage_transition (
    transition_id       BIGSERIAL    NOT NULL,
    run_id              VARCHAR(64)  NOT NULL,
    stage               VARCHAR(128) NOT NULL,
    attempt             INTEGER      NOT NULL DEFAULT 1,
    outcome             VARCHAR(32)  NOT NULL,
    duration_ms         BIGINT       NOT NULL,
    recorded_at         TIMESTAMPTZ  NOT NULL,
    CONSTRAINT pk_stage_transition PRIMARY KEY (transition_id),
    CONSTRAINT fk_stage_transition_run
        FOREIGN KEY (run_id) REFERENCES orchestration_run (run_id)
        ON DELETE CASCADE,
    CONSTRAINT ck_stage_transition_outcome CHECK (
        outcome IN ('SUCCEEDED', 'FAILED', 'SKIPPED')
    ),
    CONSTRAINT ck_stage_transition_duration CHECK (duration_ms >= 0),
    CONSTRAINT ck_stage_transition_attempt CHECK (attempt >= 1),
    CONSTRAINT uq_stage_transition_run_stage_attempt
        UNIQUE (run_id, stage, attempt)
);

CREATE INDEX ix_stage_transition_run_recorded
    ON stage_transition (run_id, recorded_at);

CREATE INDEX ix_stage_transition_run_outcome
    ON stage_transition (run_id, outcome);
