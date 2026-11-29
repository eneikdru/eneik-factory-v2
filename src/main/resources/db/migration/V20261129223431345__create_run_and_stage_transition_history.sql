-- Durable run and stage-transition history.
-- One authoritative history for resume, diagnosis and stall detection.

CREATE TABLE run (
    id                  BIGSERIAL    PRIMARY KEY,
    status              VARCHAR(32)  NOT NULL DEFAULT 'RUNNING',
    current_stage       VARCHAR(128),
    last_heartbeat_at   TIMESTAMPTZ  NOT NULL DEFAULT now(),
    failure_reason      VARCHAR(64),
    version             BIGINT       NOT NULL DEFAULT 0,
    created_at          TIMESTAMPTZ  NOT NULL DEFAULT now(),
    updated_at          TIMESTAMPTZ  NOT NULL DEFAULT now(),
    CONSTRAINT run_status_chk CHECK (status IN ('RUNNING', 'COMPLETED', 'FAILED')),
    CONSTRAINT run_failure_reason_chk CHECK (
        (status = 'FAILED' AND failure_reason IS NOT NULL)
        OR (status <> 'FAILED' AND failure_reason IS NULL)
    )
);

CREATE INDEX run_status_heartbeat_idx ON run (status, last_heartbeat_at);

CREATE TABLE run_stage_transition (
    id              BIGSERIAL    PRIMARY KEY,
    run_id          BIGINT       NOT NULL REFERENCES run (id) ON DELETE CASCADE,
    stage           VARCHAR(128) NOT NULL,
    outcome         VARCHAR(32)  NOT NULL,
    duration_ms     BIGINT       NOT NULL,
    sequence_no     BIGINT       NOT NULL,
    recorded_at     TIMESTAMPTZ  NOT NULL DEFAULT now(),
    CONSTRAINT run_stage_transition_outcome_chk CHECK (outcome IN ('SUCCEEDED', 'FAILED')),
    CONSTRAINT run_stage_transition_duration_chk CHECK (duration_ms >= 0),
    CONSTRAINT run_stage_transition_sequence_chk CHECK (sequence_no >= 0),
    CONSTRAINT run_stage_transition_run_sequence_uq UNIQUE (run_id, sequence_no)
);

CREATE INDEX run_stage_transition_run_idx ON run_stage_transition (run_id, sequence_no);

-- Resume reads the latest successful stage for a run.
CREATE INDEX run_stage_transition_success_idx
    ON run_stage_transition (run_id, sequence_no DESC)
    WHERE outcome = 'SUCCEEDED';
