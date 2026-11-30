-- Persist run and stage-transition history.
-- One authoritative history for resume, diagnosis and stall detection.

CREATE TABLE run (
    id                  BIGSERIAL    PRIMARY KEY,
    run_key             VARCHAR(128) NOT NULL,
    status              VARCHAR(32)  NOT NULL,
    current_stage       VARCHAR(128),
    last_success_stage  VARCHAR(128),
    heartbeat_at        TIMESTAMPTZ  NOT NULL DEFAULT now(),
    stall_reason        VARCHAR(256),
    version             BIGINT       NOT NULL DEFAULT 0,
    created_at          TIMESTAMPTZ  NOT NULL DEFAULT now(),
    updated_at          TIMESTAMPTZ  NOT NULL DEFAULT now(),
    CONSTRAINT run_run_key_unique UNIQUE (run_key),
    CONSTRAINT run_status_check CHECK (
        status IN ('pending', 'running', 'succeeded', 'failed', 'stalled')
    )
);

CREATE INDEX run_status_heartbeat_idx ON run (status, heartbeat_at);

CREATE TABLE run_stage_transition (
    id            BIGSERIAL    PRIMARY KEY,
    run_id        BIGINT       NOT NULL,
    stage         VARCHAR(128) NOT NULL,
    outcome       VARCHAR(32)  NOT NULL,
    duration_ms   BIGINT       NOT NULL,
    recorded_at   TIMESTAMPTZ  NOT NULL DEFAULT now(),
    CONSTRAINT run_stage_transition_run_fk
        FOREIGN KEY (run_id) REFERENCES run (id) ON DELETE CASCADE,
    CONSTRAINT run_stage_transition_outcome_check CHECK (
        outcome IN ('succeeded', 'failed', 'skipped')
    ),
    CONSTRAINT run_stage_transition_duration_check CHECK (duration_ms >= 0)
);

CREATE INDEX run_stage_transition_run_recorded_idx
    ON run_stage_transition (run_id, recorded_at);

CREATE INDEX run_stage_transition_run_stage_idx
    ON run_stage_transition (run_id, stage);
