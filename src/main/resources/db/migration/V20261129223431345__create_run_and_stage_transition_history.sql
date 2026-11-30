-- Run and stage-transition history: one authoritative record for resume,
-- diagnosis and stall detection.
-- Additive, non-destructive migration (no rollback script required).

CREATE TABLE run (
    id              UUID PRIMARY KEY,
    status          VARCHAR(32) NOT NULL,
    current_stage   VARCHAR(128),
    last_heartbeat_at TIMESTAMP WITH TIME ZONE,
    failure_reason  VARCHAR(64),
    created_at      TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at      TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    version         BIGINT NOT NULL DEFAULT 0,
    CONSTRAINT run_status_check CHECK (
        status IN ('PENDING', 'RUNNING', 'SUCCEEDED', 'FAILED', 'STALLED')
    ),
    CONSTRAINT run_failure_reason_check CHECK (
        failure_reason IS NULL OR failure_reason IN ('STALL', 'ERROR', 'CANCELLED')
    )
);

CREATE INDEX run_status_idx ON run (status);
CREATE INDEX run_last_heartbeat_idx ON run (last_heartbeat_at);

CREATE TABLE stage_transition (
    id              UUID PRIMARY KEY,
    run_id          UUID NOT NULL,
    stage           VARCHAR(128) NOT NULL,
    outcome         VARCHAR(32) NOT NULL,
    duration_ms     BIGINT NOT NULL,
    sequence_no     BIGINT NOT NULL,
    recorded_at     TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT stage_transition_run_fk FOREIGN KEY (run_id)
        REFERENCES run (id) ON DELETE CASCADE,
    CONSTRAINT stage_transition_outcome_check CHECK (
        outcome IN ('SUCCEEDED', 'FAILED', 'SKIPPED')
    ),
    CONSTRAINT stage_transition_duration_check CHECK (duration_ms >= 0),
    CONSTRAINT stage_transition_sequence_check CHECK (sequence_no >= 0),
    -- A completed stage is recorded at most once per run: resume can never
    -- repeat a stage that already succeeded.
    CONSTRAINT stage_transition_run_stage_unique UNIQUE (run_id, stage),
    CONSTRAINT stage_transition_run_sequence_unique UNIQUE (run_id, sequence_no)
);

CREATE INDEX stage_transition_run_recorded_idx
    ON stage_transition (run_id, recorded_at);
