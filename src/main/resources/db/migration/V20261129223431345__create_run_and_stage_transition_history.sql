-- Run and stage-transition history for durable resume, diagnosis and stall detection.
-- Append-only transition log; run row carries the CAS version used for optimistic concurrency.

CREATE TABLE run (
    id              UUID            NOT NULL,
    workflow_key    VARCHAR(255)    NOT NULL,
    status          VARCHAR(32)     NOT NULL,
    current_stage   VARCHAR(128),
    last_heartbeat_at TIMESTAMPTZ,
    failure_reason  VARCHAR(1024),
    version         BIGINT          NOT NULL DEFAULT 0,
    created_at      TIMESTAMPTZ     NOT NULL DEFAULT now(),
    updated_at      TIMESTAMPTZ     NOT NULL DEFAULT now(),
    CONSTRAINT pk_run PRIMARY KEY (id),
    CONSTRAINT ck_run_status CHECK (status IN (
        'PENDING', 'RUNNING', 'STALLED', 'FAILED', 'COMPLETED', 'CANCELLED'
    ))
);

CREATE INDEX ix_run_status_heartbeat
    ON run (status, last_heartbeat_at);

CREATE INDEX ix_run_workflow_key
    ON run (workflow_key);

CREATE TABLE stage_transition (
    id              BIGSERIAL       NOT NULL,
    run_id          UUID            NOT NULL,
    stage           VARCHAR(128)    NOT NULL,
    outcome         VARCHAR(32)     NOT NULL,
    duration_ms     BIGINT          NOT NULL,
    sequence_no     INTEGER         NOT NULL,
    recorded_at     TIMESTAMPTZ     NOT NULL DEFAULT now(),
    CONSTRAINT pk_stage_transition PRIMARY KEY (id),
    CONSTRAINT fk_stage_transition_run
        FOREIGN KEY (run_id) REFERENCES run (id) ON DELETE CASCADE,
    CONSTRAINT ck_stage_transition_outcome CHECK (outcome IN (
        'SUCCEEDED', 'FAILED', 'SKIPPED', 'CANCELLED'
    )),
    CONSTRAINT ck_stage_transition_duration CHECK (duration_ms >= 0),
    CONSTRAINT ck_stage_transition_sequence CHECK (sequence_no >= 0),
    CONSTRAINT uq_stage_transition_run_sequence UNIQUE (run_id, sequence_no)
);

CREATE INDEX ix_stage_transition_run_recorded
    ON stage_transition (run_id, recorded_at);

CREATE INDEX ix_stage_transition_run_stage_outcome
    ON stage_transition (run_id, stage, outcome);
