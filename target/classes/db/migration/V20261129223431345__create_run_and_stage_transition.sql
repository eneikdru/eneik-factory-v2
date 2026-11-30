-- Run and stage-transition persistence.
-- One authoritative history: resume, diagnosis and stall detection all read from here.

CREATE TABLE IF NOT EXISTS run (
    id              UUID        PRIMARY KEY,
    status          VARCHAR(32) NOT NULL,
    current_stage   VARCHAR(128),
    last_heartbeat_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    version         BIGINT      NOT NULL DEFAULT 0,
    created_at      TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at      TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT run_status_check CHECK (
        status IN ('PENDING', 'RUNNING', 'SUCCEEDED', 'FAILED', 'STALLED', 'CANCELLED')
    )
);

CREATE INDEX IF NOT EXISTS idx_run_status_heartbeat
    ON run (status, last_heartbeat_at);

CREATE TABLE IF NOT EXISTS stage_transition (
    id           BIGSERIAL   PRIMARY KEY,
    run_id       UUID        NOT NULL,
    stage        VARCHAR(128) NOT NULL,
    outcome      VARCHAR(32) NOT NULL,
    duration_ms  BIGINT      NOT NULL,
    attempt      INTEGER     NOT NULL DEFAULT 1,
    detail       TEXT,
    recorded_at  TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT stage_transition_run_fk
        FOREIGN KEY (run_id) REFERENCES run (id) ON DELETE CASCADE,
    CONSTRAINT stage_transition_outcome_check CHECK (
        outcome IN ('STARTED', 'SUCCEEDED', 'FAILED', 'SKIPPED', 'STALLED')
    ),
    CONSTRAINT stage_transition_duration_check CHECK (duration_ms >= 0),
    CONSTRAINT stage_transition_attempt_check CHECK (attempt >= 1)
);

-- Resume lookup: latest successful stage for a run.
CREATE INDEX IF NOT EXISTS idx_stage_transition_run_stage_recorded
    ON stage_transition (run_id, stage, recorded_at DESC);

-- Diagnosis / stall detection: scan by outcome over time.
CREATE INDEX IF NOT EXISTS idx_stage_transition_outcome_recorded
    ON stage_transition (outcome, recorded_at DESC);

-- A stage may not be recorded as SUCCEEDED more than once per run,
-- so a crash-resume can never repeat a completed stage.
CREATE UNIQUE INDEX IF NOT EXISTS uq_stage_transition_run_stage_succeeded
    ON stage_transition (run_id, stage)
    WHERE outcome = 'SUCCEEDED';
