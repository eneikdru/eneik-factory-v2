-- Run and stage-transition history: the single authoritative record of
-- every stage transition of a run. Written once per transition, never
-- mutated in place except through guarded compare-and-swap updates.

CREATE TABLE run_stage_transition (
    id              BIGSERIAL    PRIMARY KEY,
    run_id          VARCHAR(64)  NOT NULL,
    stage           VARCHAR(64)  NOT NULL,
    outcome         VARCHAR(16)  NOT NULL,
    duration_millis BIGINT       NOT NULL DEFAULT 0,
    sequence_no     BIGINT       NOT NULL,
    recorded_at     TIMESTAMPTZ  NOT NULL DEFAULT now(),
    CONSTRAINT uq_run_stage_transition_run_stage UNIQUE (run_id, stage),
    CONSTRAINT ck_run_stage_transition_outcome
        CHECK (outcome IN ('SUCCEEDED', 'FAILED', 'STALLED')),
    CONSTRAINT ck_run_stage_transition_duration
        CHECK (duration_millis >= 0),
    CONSTRAINT ck_run_stage_transition_sequence
        CHECK (sequence_no >= 0)
);

CREATE INDEX ix_run_stage_transition_run_sequence
    ON run_stage_transition (run_id, sequence_no);

-- Run-level bookkeeping: last successful stage, heartbeat and terminal state.
CREATE TABLE run_state (
    run_id              VARCHAR(64) PRIMARY KEY,
    last_success_stage  VARCHAR(64),
    last_heartbeat_at   TIMESTAMPTZ NOT NULL DEFAULT now(),
    status              VARCHAR(16) NOT NULL DEFAULT 'RUNNING',
    failure_reason      VARCHAR(255),
    version             BIGINT      NOT NULL DEFAULT 0,
    CONSTRAINT ck_run_state_status
        CHECK (status IN ('RUNNING', 'FAILED', 'COMPLETED'))
);
