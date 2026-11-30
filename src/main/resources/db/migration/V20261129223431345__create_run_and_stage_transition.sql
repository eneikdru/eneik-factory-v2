-- Run and stage-transition history for durable resume, diagnosis and stall detection.
-- Single authoritative history: every stage transition is one row.

CREATE TABLE run (
    id                  UUID PRIMARY KEY,
    status              VARCHAR(32) NOT NULL,
    current_stage       VARCHAR(128),
    last_success_stage  VARCHAR(128),
    attempt             INTEGER NOT NULL DEFAULT 0,
    last_heartbeat_at   TIMESTAMPTZ,
    failure_reason      VARCHAR(64),
    created_at          TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at          TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT run_status_check CHECK (
        status IN ('PENDING', 'RUNNING', 'SUCCEEDED', 'FAILED', 'STALLED')
    ),
    CONSTRAINT run_attempt_non_negative CHECK (attempt >= 0)
);

CREATE TABLE stage_transition (
    id              BIGSERIAL PRIMARY KEY,
    run_id          UUID NOT NULL REFERENCES run (id) ON DELETE CASCADE,
    stage           VARCHAR(128) NOT NULL,
    attempt         INTEGER NOT NULL,
    outcome         VARCHAR(32) NOT NULL,
    duration_millis BIGINT NOT NULL,
    recorded_at     TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT stage_transition_outcome_check CHECK (
        outcome IN ('STARTED', 'SUCCEEDED', 'FAILED', 'SKIPPED')
    ),
    CONSTRAINT stage_transition_duration_non_negative CHECK (duration_millis >= 0),
    CONSTRAINT stage_transition_attempt_non_negative CHECK (attempt >= 0),
    CONSTRAINT stage_transition_unique_attempt UNIQUE (run_id, stage, attempt)
);

CREATE INDEX stage_transition_run_recorded_idx
    ON stage_transition (run_id, recorded_at);

CREATE INDEX run_status_heartbeat_idx
    ON run (status, last_heartbeat_at);
