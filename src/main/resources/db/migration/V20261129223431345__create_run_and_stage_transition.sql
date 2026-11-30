-- Persist run and stage-transition history.
-- One authoritative history for resume, diagnosis and stall detection.

CREATE TABLE run (
    id              UUID            NOT NULL,
    status          VARCHAR(32)     NOT NULL,
    current_stage   VARCHAR(128),
    attempt         INTEGER         NOT NULL DEFAULT 1,
    heartbeat_at    TIMESTAMP WITH TIME ZONE,
    stall_reason    VARCHAR(512),
    created_at      TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at      TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    -- Monotonic guard for compare-and-swap updates: UPDATE ... WHERE id = ? AND version = ?
    version         BIGINT          NOT NULL DEFAULT 0,
    CONSTRAINT pk_run PRIMARY KEY (id),
    CONSTRAINT ck_run_status CHECK (status IN ('PENDING', 'RUNNING', 'COMPLETED', 'FAILED', 'STALLED')),
    CONSTRAINT ck_run_attempt CHECK (attempt >= 1),
    CONSTRAINT ck_run_version CHECK (version >= 0),
    CONSTRAINT ck_run_stall_reason CHECK (status <> 'STALLED' OR stall_reason IS NOT NULL)
);

CREATE INDEX ix_run_status_heartbeat ON run (status, heartbeat_at);

CREATE TABLE stage_transition (
    id              UUID            NOT NULL,
    run_id          UUID            NOT NULL,
    stage           VARCHAR(128)    NOT NULL,
    attempt         INTEGER         NOT NULL DEFAULT 1,
    outcome         VARCHAR(32)     NOT NULL,
    duration_ms     BIGINT          NOT NULL,
    recorded_at     TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT pk_stage_transition PRIMARY KEY (id),
    CONSTRAINT fk_stage_transition_run FOREIGN KEY (run_id) REFERENCES run (id) ON DELETE CASCADE,
    CONSTRAINT ck_stage_transition_outcome CHECK (outcome IN ('SUCCEEDED', 'FAILED', 'SKIPPED')),
    CONSTRAINT ck_stage_transition_duration CHECK (duration_ms >= 0),
    CONSTRAINT ck_stage_transition_attempt CHECK (attempt >= 1),
    -- A completed stage must never be recorded twice for the same run attempt.
    CONSTRAINT uq_stage_transition_run_stage_attempt UNIQUE (run_id, stage, attempt)
);

CREATE INDEX ix_stage_transition_run_recorded ON stage_transition (run_id, recorded_at);
