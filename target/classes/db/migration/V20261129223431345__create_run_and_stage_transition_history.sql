-- Run and stage-transition history for durable resume, diagnosis and stall detection.
-- Single authoritative history: every stage completion is one atomic insert.

CREATE TABLE run (
    id              BIGSERIAL    PRIMARY KEY,
    status          VARCHAR(32)  NOT NULL DEFAULT 'RUNNING',
    current_stage   VARCHAR(128),
    version         BIGINT       NOT NULL DEFAULT 0,
    heartbeat_at    TIMESTAMPTZ  NOT NULL DEFAULT now(),
    stall_reason    VARCHAR(256),
    created_at      TIMESTAMPTZ  NOT NULL DEFAULT now(),
    updated_at      TIMESTAMPTZ  NOT NULL DEFAULT now(),
    CONSTRAINT run_status_chk CHECK (status IN ('RUNNING', 'COMPLETED', 'FAILED', 'STALLED'))
);

CREATE INDEX run_status_heartbeat_idx ON run (status, heartbeat_at);

CREATE TABLE run_stage_transition (
    id              BIGSERIAL    PRIMARY KEY,
    run_id          BIGINT       NOT NULL REFERENCES run (id) ON DELETE CASCADE,
    stage           VARCHAR(128) NOT NULL,
    attempt         INTEGER      NOT NULL DEFAULT 1,
    outcome         VARCHAR(32)  NOT NULL,
    duration_ms     BIGINT       NOT NULL,
    recorded_at     TIMESTAMPTZ  NOT NULL DEFAULT now(),
    CONSTRAINT run_stage_transition_outcome_chk
        CHECK (outcome IN ('SUCCEEDED', 'FAILED', 'SKIPPED')),
    CONSTRAINT run_stage_transition_duration_chk CHECK (duration_ms >= 0),
    CONSTRAINT run_stage_transition_attempt_chk CHECK (attempt >= 1),
    CONSTRAINT run_stage_transition_unique UNIQUE (run_id, stage, attempt)
);

CREATE INDEX run_stage_transition_run_idx ON run_stage_transition (run_id, recorded_at);
