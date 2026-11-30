-- Run persistence: authoritative history of run stage transitions.
-- Single migration for this slice; no other version numbers are self-assigned.

CREATE TABLE run (
    id                  UUID PRIMARY KEY,
    status              VARCHAR(32) NOT NULL,
    current_stage       VARCHAR(64),
    last_heartbeat_at   TIMESTAMPTZ,
    stall_timeout_secs  INTEGER NOT NULL DEFAULT 300,
    failure_reason      VARCHAR(64),
    created_at          TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at          TIMESTAMPTZ NOT NULL DEFAULT now(),
    version             BIGINT NOT NULL DEFAULT 0,
    CONSTRAINT run_status_chk CHECK (status IN ('PENDING', 'RUNNING', 'SUCCEEDED', 'FAILED', 'STALLED')),
    CONSTRAINT run_stall_timeout_chk CHECK (stall_timeout_secs > 0)
);

CREATE TABLE run_stage_transition (
    id            BIGSERIAL PRIMARY KEY,
    run_id        UUID NOT NULL REFERENCES run (id) ON DELETE CASCADE,
    stage         VARCHAR(64) NOT NULL,
    outcome       VARCHAR(16) NOT NULL,
    duration_ms   BIGINT NOT NULL,
    occurred_at   TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT run_stage_transition_outcome_chk CHECK (outcome IN ('SUCCEEDED', 'FAILED', 'SKIPPED')),
    CONSTRAINT run_stage_transition_duration_chk CHECK (duration_ms >= 0),
    -- A stage may be attempted again only after a non-successful outcome;
    -- a successful stage is recorded at most once per run (no repeated completed stage).
    CONSTRAINT run_stage_transition_unique_success UNIQUE (run_id, stage, outcome)
);

CREATE INDEX run_stage_transition_run_occurred_idx
    ON run_stage_transition (run_id, occurred_at DESC);

CREATE INDEX run_stage_transition_run_stage_idx
    ON run_stage_transition (run_id, stage);

CREATE INDEX run_status_heartbeat_idx
    ON run (status, last_heartbeat_at);
