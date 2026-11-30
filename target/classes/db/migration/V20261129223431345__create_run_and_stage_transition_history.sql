-- Run and stage-transition history for durable resume, diagnosis and stall detection.
-- Single authoritative history: every stage completion is one transition row.

CREATE TABLE run (
    id                  UUID            NOT NULL,
    status              VARCHAR(32)     NOT NULL,
    current_stage       VARCHAR(128),
    last_heartbeat_at   TIMESTAMP WITH TIME ZONE,
    failure_reason      VARCHAR(512),
    version             BIGINT          NOT NULL DEFAULT 0,
    created_at          TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at          TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT pk_run PRIMARY KEY (id),
    CONSTRAINT ck_run_status CHECK (status IN ('PENDING', 'RUNNING', 'COMPLETED', 'FAILED', 'STALLED'))
);

CREATE INDEX ix_run_status_heartbeat ON run (status, last_heartbeat_at);

CREATE TABLE run_stage_transition (
    id              BIGSERIAL       NOT NULL,
    run_id          UUID            NOT NULL,
    stage           VARCHAR(128)    NOT NULL,
    outcome         VARCHAR(32)     NOT NULL,
    duration_ms     BIGINT          NOT NULL,
    sequence_no     BIGINT          NOT NULL,
    occurred_at     TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT pk_run_stage_transition PRIMARY KEY (id),
    CONSTRAINT fk_run_stage_transition_run FOREIGN KEY (run_id) REFERENCES run (id) ON DELETE CASCADE,
    CONSTRAINT ck_run_stage_transition_outcome CHECK (outcome IN ('SUCCEEDED', 'FAILED', 'SKIPPED')),
    CONSTRAINT ck_run_stage_transition_duration CHECK (duration_ms >= 0),
    CONSTRAINT uq_run_stage_transition_sequence UNIQUE (run_id, sequence_no)
);

CREATE INDEX ix_run_stage_transition_run_occurred ON run_stage_transition (run_id, occurred_at);
