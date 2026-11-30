-- Run and stage-transition persistence for durable, resumable run history.
-- One authoritative history: resume, diagnosis and stall detection all read from here.

CREATE TABLE run (
    id                BIGSERIAL    PRIMARY KEY,
    status            VARCHAR(32)  NOT NULL DEFAULT 'RUNNING',
    current_stage     VARCHAR(128),
    last_heartbeat_at TIMESTAMPTZ  NOT NULL DEFAULT now(),
    failure_reason    VARCHAR(64),
    created_at        TIMESTAMPTZ  NOT NULL DEFAULT now(),
    updated_at        TIMESTAMPTZ  NOT NULL DEFAULT now(),
    CONSTRAINT run_status_check
        CHECK (status IN ('RUNNING', 'COMPLETED', 'FAILED')),
    CONSTRAINT run_failure_reason_check
        CHECK (failure_reason IS NULL OR failure_reason IN ('STALL', 'ERROR', 'CANCELLED'))
);

CREATE INDEX run_status_heartbeat_idx
    ON run (status, last_heartbeat_at);

CREATE TABLE stage_transition (
    id           BIGSERIAL    PRIMARY KEY,
    run_id       BIGINT       NOT NULL,
    stage        VARCHAR(128) NOT NULL,
    outcome      VARCHAR(32)  NOT NULL,
    duration_ms  BIGINT       NOT NULL,
    recorded_at  TIMESTAMPTZ  NOT NULL DEFAULT now(),
    CONSTRAINT stage_transition_run_fk
        FOREIGN KEY (run_id) REFERENCES run (id) ON DELETE CASCADE,
    CONSTRAINT stage_transition_outcome_check
        CHECK (outcome IN ('SUCCEEDED', 'FAILED', 'SKIPPED')),
    CONSTRAINT stage_transition_duration_check
        CHECK (duration_ms >= 0),
    -- Compare-and-swap guard: a stage may be recorded at most once per run,
    -- so a concurrent duplicate write fails instead of silently overwriting.
    CONSTRAINT stage_transition_run_stage_unique
        UNIQUE (run_id, stage)
);

CREATE INDEX stage_transition_run_recorded_idx
    ON stage_transition (run_id, recorded_at);
