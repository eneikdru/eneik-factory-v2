-- Run and stage-transition history: single authoritative record of every
-- stage transition for a run. Resume, diagnosis and stall detection all read
-- from this table. Writes are append-only; the unique key on
-- (run_id, stage, attempt) gives compare-and-swap semantics for concurrent
-- writers of the same stage attempt.

CREATE TABLE IF NOT EXISTS run_stage_transition (
    id              BIGSERIAL    PRIMARY KEY,
    run_id          VARCHAR(64)  NOT NULL,
    stage           VARCHAR(64)  NOT NULL,
    attempt         INTEGER      NOT NULL DEFAULT 1,
    outcome         VARCHAR(32)  NOT NULL,
    duration_millis BIGINT       NOT NULL DEFAULT 0,
    recorded_at     TIMESTAMPTZ  NOT NULL DEFAULT now(),
    CONSTRAINT uq_run_stage_transition_attempt
        UNIQUE (run_id, stage, attempt),
    CONSTRAINT ck_run_stage_transition_outcome
        CHECK (outcome IN ('SUCCEEDED', 'FAILED', 'STALLED', 'SKIPPED')),
    CONSTRAINT ck_run_stage_transition_duration
        CHECK (duration_millis >= 0)
);

CREATE INDEX IF NOT EXISTS ix_run_stage_transition_run_recorded
    ON run_stage_transition (run_id, recorded_at DESC);

CREATE INDEX IF NOT EXISTS ix_run_stage_transition_run_stage
    ON run_stage_transition (run_id, stage);
