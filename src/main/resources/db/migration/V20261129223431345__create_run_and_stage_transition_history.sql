-- Run and stage-transition history for durable resume, diagnosis and stall detection.
-- Single migration for this slice; version reserved by the orchestrator.

CREATE TABLE run (
    id              BIGSERIAL    PRIMARY KEY,
    status          VARCHAR(32)  NOT NULL,
    current_stage   VARCHAR(128),
    last_heartbeat  TIMESTAMPTZ  NOT NULL,
    failure_reason  VARCHAR(512),
    created_at      TIMESTAMPTZ  NOT NULL DEFAULT now(),
    updated_at      TIMESTAMPTZ  NOT NULL DEFAULT now(),
    CONSTRAINT run_status_chk CHECK (status IN ('RUNNING', 'COMPLETED', 'FAILED'))
);

CREATE INDEX run_status_heartbeat_idx ON run (status, last_heartbeat);

CREATE TABLE stage_transition (
    id            BIGSERIAL    PRIMARY KEY,
    run_id        BIGINT       NOT NULL REFERENCES run (id) ON DELETE CASCADE,
    stage         VARCHAR(128) NOT NULL,
    attempt       INTEGER      NOT NULL DEFAULT 1,
    outcome       VARCHAR(32)  NOT NULL,
    duration_ms   BIGINT       NOT NULL,
    recorded_at   TIMESTAMPTZ  NOT NULL DEFAULT now(),
    CONSTRAINT stage_transition_outcome_chk CHECK (outcome IN ('SUCCEEDED', 'FAILED', 'SKIPPED')),
    CONSTRAINT stage_transition_duration_chk CHECK (duration_ms >= 0),
    CONSTRAINT stage_transition_attempt_chk CHECK (attempt >= 1),
    CONSTRAINT stage_transition_run_stage_attempt_uk UNIQUE (run_id, stage, attempt)
);

CREATE INDEX stage_transition_run_recorded_idx ON stage_transition (run_id, recorded_at);
