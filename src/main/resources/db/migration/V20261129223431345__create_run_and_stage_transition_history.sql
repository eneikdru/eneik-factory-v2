-- Run and stage-transition history for durable run persistence.
-- One authoritative history: resume, diagnosis and stall detection all read from here.

CREATE TABLE run (
    id              UUID            NOT NULL,
    status          VARCHAR(32)     NOT NULL,
    current_stage   VARCHAR(128),
    last_heartbeat  TIMESTAMPTZ     NOT NULL,
    version         BIGINT          NOT NULL DEFAULT 0,
    created_at      TIMESTAMPTZ     NOT NULL DEFAULT now(),
    updated_at      TIMESTAMPTZ     NOT NULL DEFAULT now(),
    CONSTRAINT pk_run PRIMARY KEY (id),
    CONSTRAINT ck_run_status CHECK (status IN ('PENDING', 'RUNNING', 'FAILED', 'COMPLETED', 'STALLED'))
);

-- Stall detector scans runs whose heartbeat is older than the timeout.
CREATE INDEX ix_run_status_heartbeat ON run (status, last_heartbeat);

CREATE TABLE stage_transition (
    id              BIGSERIAL       NOT NULL,
    run_id          UUID            NOT NULL,
    stage           VARCHAR(128)    NOT NULL,
    outcome         VARCHAR(32)     NOT NULL,
    duration_ms     BIGINT          NOT NULL,
    sequence_no     BIGINT          NOT NULL,
    recorded_at     TIMESTAMPTZ     NOT NULL DEFAULT now(),
    CONSTRAINT pk_stage_transition PRIMARY KEY (id),
    CONSTRAINT fk_stage_transition_run FOREIGN KEY (run_id) REFERENCES run (id) ON DELETE CASCADE,
    CONSTRAINT ck_stage_transition_outcome CHECK (outcome IN ('SUCCEEDED', 'FAILED', 'SKIPPED')),
    CONSTRAINT ck_stage_transition_duration CHECK (duration_ms >= 0),
    CONSTRAINT uq_stage_transition_run_stage UNIQUE (run_id, stage),
    CONSTRAINT uq_stage_transition_run_sequence UNIQUE (run_id, sequence_no)
);

-- Resume reads the highest successful sequence for a run.
CREATE INDEX ix_stage_transition_run_outcome ON stage_transition (run_id, outcome, sequence_no DESC);
