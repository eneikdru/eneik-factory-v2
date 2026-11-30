-- Run persistence and stage-transition history.
-- Backs com.eneik.factory.v2.persistence.RunStore.
-- One authoritative history for resume, diagnosis and stall detection.

CREATE TABLE IF NOT EXISTS run (
    id                 UUID        NOT NULL PRIMARY KEY,
    status             VARCHAR(16) NOT NULL,
    attempt            INTEGER     NOT NULL DEFAULT 0,
    current_stage      VARCHAR(128),
    last_success_stage VARCHAR(128),
    failure_reason     VARCHAR(64),
    last_heartbeat_at  TIMESTAMP WITH TIME ZONE,
    created_at         TIMESTAMP WITH TIME ZONE NOT NULL,
    updated_at         TIMESTAMP WITH TIME ZONE NOT NULL,
    CONSTRAINT run_status_check CHECK (
        status IN ('PENDING', 'RUNNING', 'SUCCEEDED', 'FAILED', 'STALLED')
    )
);

CREATE INDEX IF NOT EXISTS idx_run_status_heartbeat
    ON run (status, last_heartbeat_at);

CREATE TABLE IF NOT EXISTS stage_transition (
    id              BIGSERIAL   NOT NULL PRIMARY KEY,
    run_id          UUID        NOT NULL,
    stage           VARCHAR(128) NOT NULL,
    attempt         INTEGER     NOT NULL,
    outcome         VARCHAR(16) NOT NULL,
    duration_millis BIGINT      NOT NULL,
    recorded_at     TIMESTAMP WITH TIME ZONE NOT NULL,
    CONSTRAINT stage_transition_run_fk
        FOREIGN KEY (run_id) REFERENCES run (id) ON DELETE CASCADE,
    CONSTRAINT stage_transition_outcome_check CHECK (
        outcome IN ('STARTED', 'SUCCEEDED', 'FAILED', 'SKIPPED')
    ),
    CONSTRAINT stage_transition_duration_check CHECK (duration_millis >= 0),
    CONSTRAINT stage_transition_unique_attempt UNIQUE (run_id, stage, attempt)
);

CREATE INDEX IF NOT EXISTS idx_stage_transition_run_recorded
    ON stage_transition (run_id, recorded_at);
