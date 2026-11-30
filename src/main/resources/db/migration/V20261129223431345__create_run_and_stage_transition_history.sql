-- Run persistence and stage-transition history.
-- Single authoritative history for resume, diagnosis and stall detection.

CREATE TABLE run (
    id                  BIGSERIAL    PRIMARY KEY,
    run_key             VARCHAR(128) NOT NULL,
    status              VARCHAR(32)  NOT NULL,
    current_stage       VARCHAR(128),
    last_heartbeat_at   TIMESTAMPTZ  NOT NULL DEFAULT now(),
    failure_reason      VARCHAR(64),
    version             BIGINT       NOT NULL DEFAULT 0,
    created_at          TIMESTAMPTZ  NOT NULL DEFAULT now(),
    updated_at          TIMESTAMPTZ  NOT NULL DEFAULT now(),
    CONSTRAINT uq_run_run_key UNIQUE (run_key),
    CONSTRAINT ck_run_status CHECK (
        status IN ('pending', 'running', 'succeeded', 'failed', 'cancelled')
    ),
    CONSTRAINT ck_run_failure_reason CHECK (
        failure_reason IS NULL
        OR failure_reason IN ('stall', 'error', 'cancelled', 'timeout')
    )
);

CREATE INDEX ix_run_status_heartbeat ON run (status, last_heartbeat_at);

CREATE TABLE run_stage_transition (
    id              BIGSERIAL    PRIMARY KEY,
    run_id          BIGINT       NOT NULL,
    stage           VARCHAR(128) NOT NULL,
    outcome         VARCHAR(32)  NOT NULL,
    duration_ms     BIGINT       NOT NULL,
    sequence_no     BIGINT       NOT NULL,
    recorded_at     TIMESTAMPTZ  NOT NULL DEFAULT now(),
    CONSTRAINT fk_run_stage_transition_run
        FOREIGN KEY (run_id) REFERENCES run (id) ON DELETE CASCADE,
    CONSTRAINT uq_run_stage_transition_run_stage UNIQUE (run_id, stage),
    CONSTRAINT uq_run_stage_transition_run_seq UNIQUE (run_id, sequence_no),
    CONSTRAINT ck_run_stage_transition_outcome CHECK (
        outcome IN ('succeeded', 'failed', 'skipped')
    ),
    CONSTRAINT ck_run_stage_transition_duration CHECK (duration_ms >= 0)
);

CREATE INDEX ix_run_stage_transition_run_recorded
    ON run_stage_transition (run_id, recorded_at);
