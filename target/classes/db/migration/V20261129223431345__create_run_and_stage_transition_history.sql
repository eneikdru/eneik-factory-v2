-- Run persistence: authoritative run state + append-only stage-transition history.
-- Role: BARCAN-TAG-08 (Data Engineer / DBA)
-- Invariants: atomic single-write transition records, compare-and-swap on run state,
-- durable heartbeat for stall detection, no lost updates under concurrent writers.

CREATE TABLE run (
    id                  UUID            NOT NULL,
    status              VARCHAR(32)     NOT NULL,
    current_stage       VARCHAR(128),
    last_heartbeat_at   TIMESTAMP WITH TIME ZONE,
    stall_reason        VARCHAR(512),
    version             BIGINT          NOT NULL DEFAULT 0,
    created_at          TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at          TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT pk_run PRIMARY KEY (id),
    CONSTRAINT ck_run_status CHECK (status IN ('PENDING', 'RUNNING', 'COMPLETED', 'FAILED', 'STALLED'))
);

CREATE INDEX ix_run_status_heartbeat ON run (status, last_heartbeat_at);

CREATE TABLE run_stage_transition (
    id              UUID            NOT NULL,
    run_id          UUID            NOT NULL,
    sequence_no     INTEGER         NOT NULL,
    stage           VARCHAR(128)    NOT NULL,
    outcome         VARCHAR(32)     NOT NULL,
    duration_ms     BIGINT          NOT NULL,
    recorded_at     TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT pk_run_stage_transition PRIMARY KEY (id),
    CONSTRAINT fk_run_stage_transition_run FOREIGN KEY (run_id) REFERENCES run (id) ON DELETE CASCADE,
    CONSTRAINT uq_run_stage_transition_sequence UNIQUE (run_id, sequence_no),
    CONSTRAINT ck_run_stage_transition_outcome CHECK (outcome IN ('SUCCEEDED', 'FAILED', 'SKIPPED')),
    CONSTRAINT ck_run_stage_transition_duration CHECK (duration_ms >= 0)
);

CREATE INDEX ix_run_stage_transition_run_recorded ON run_stage_transition (run_id, recorded_at);
