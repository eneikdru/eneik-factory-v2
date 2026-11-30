-- Run and stage-transition history for durable resume, diagnosis and stall detection.
-- Single migration for this slice; no table here is defined by any earlier migration.

CREATE TABLE run (
    id                  UUID         NOT NULL,
    status              VARCHAR(32)  NOT NULL,
    current_stage       VARCHAR(128),
    last_success_stage  VARCHAR(128),
    heartbeat_at        TIMESTAMP WITH TIME ZONE,
    stall_timeout_secs  INTEGER      NOT NULL DEFAULT 900,
    failure_reason      VARCHAR(512),
    created_at          TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at          TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    version             BIGINT       NOT NULL DEFAULT 0,
    CONSTRAINT pk_run PRIMARY KEY (id),
    CONSTRAINT ck_run_status CHECK (status IN ('PENDING', 'RUNNING', 'FAILED', 'COMPLETED', 'STALLED'))
);

CREATE TABLE stage_transition (
    id              BIGSERIAL    NOT NULL,
    run_id          UUID         NOT NULL,
    stage           VARCHAR(128) NOT NULL,
    outcome         VARCHAR(32)  NOT NULL,
    duration_millis BIGINT       NOT NULL,
    sequence_no     INTEGER      NOT NULL,
    recorded_at     TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT pk_stage_transition PRIMARY KEY (id),
    CONSTRAINT fk_stage_transition_run FOREIGN KEY (run_id) REFERENCES run (id) ON DELETE CASCADE,
    CONSTRAINT ck_stage_transition_outcome CHECK (outcome IN ('SUCCEEDED', 'FAILED', 'SKIPPED')),
    CONSTRAINT ck_stage_transition_duration CHECK (duration_millis >= 0),
    CONSTRAINT uq_stage_transition_run_sequence UNIQUE (run_id, sequence_no)
);

-- A stage may only be recorded as SUCCEEDED once per run: prevents a completed
-- stage from being repeated after a crash-and-resume cycle.
CREATE UNIQUE INDEX uq_stage_transition_run_stage_succeeded
    ON stage_transition (run_id, stage)
    WHERE outcome = 'SUCCEEDED';

CREATE INDEX ix_stage_transition_run_recorded
    ON stage_transition (run_id, recorded_at);

CREATE INDEX ix_run_status_heartbeat
    ON run (status, heartbeat_at);
