-- Run and stage-transition persistence for durable resume, diagnosis and stall detection.
-- Single authoritative history: every stage transition is one row, written atomically.

CREATE TABLE run (
    id              UUID            NOT NULL,
    status          VARCHAR(32)     NOT NULL,
    current_stage   VARCHAR(128),
    last_heartbeat  TIMESTAMP WITH TIME ZONE,
    failure_reason  VARCHAR(512),
    version         BIGINT          NOT NULL DEFAULT 0,
    created_at      TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at      TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT pk_run PRIMARY KEY (id),
    CONSTRAINT ck_run_status CHECK (status IN ('PENDING', 'RUNNING', 'COMPLETED', 'FAILED', 'STALLED'))
);

CREATE INDEX ix_run_status_heartbeat ON run (status, last_heartbeat);

CREATE TABLE stage_transition (
    id              UUID            NOT NULL,
    run_id          UUID            NOT NULL,
    stage           VARCHAR(128)    NOT NULL,
    outcome         VARCHAR(32)     NOT NULL,
    duration_millis BIGINT          NOT NULL,
    sequence_no     INTEGER         NOT NULL,
    recorded_at     TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT pk_stage_transition PRIMARY KEY (id),
    CONSTRAINT fk_stage_transition_run FOREIGN KEY (run_id) REFERENCES run (id) ON DELETE CASCADE,
    CONSTRAINT uq_stage_transition_run_stage UNIQUE (run_id, stage),
    CONSTRAINT uq_stage_transition_run_sequence UNIQUE (run_id, sequence_no),
    CONSTRAINT ck_stage_transition_outcome CHECK (outcome IN ('SUCCEEDED', 'FAILED', 'SKIPPED')),
    CONSTRAINT ck_stage_transition_duration CHECK (duration_millis >= 0)
);

CREATE INDEX ix_stage_transition_run_recorded ON stage_transition (run_id, recorded_at);
