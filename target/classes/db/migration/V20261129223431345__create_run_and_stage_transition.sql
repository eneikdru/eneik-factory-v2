-- Run persistence: authoritative run state plus append-only stage transition history.
-- Version reserved by the orchestrator; do not renumber.

CREATE TABLE run (
    id              VARCHAR(64)  NOT NULL,
    status          VARCHAR(32)  NOT NULL,
    current_stage   VARCHAR(64),
    last_success_stage VARCHAR(64),
    stall_reason    VARCHAR(255),
    heartbeat_at    TIMESTAMP WITH TIME ZONE,
    created_at      TIMESTAMP WITH TIME ZONE NOT NULL,
    updated_at      TIMESTAMP WITH TIME ZONE NOT NULL,
    version         BIGINT       NOT NULL DEFAULT 0,
    CONSTRAINT pk_run PRIMARY KEY (id),
    CONSTRAINT ck_run_status CHECK (status IN ('RUNNING', 'COMPLETED', 'FAILED'))
);

CREATE TABLE stage_transition (
    id              BIGINT       NOT NULL,
    run_id          VARCHAR(64)  NOT NULL,
    stage           VARCHAR(64)  NOT NULL,
    outcome         VARCHAR(32)  NOT NULL,
    duration_millis BIGINT       NOT NULL,
    occurred_at     TIMESTAMP WITH TIME ZONE NOT NULL,
    sequence_no     BIGINT       NOT NULL,
    CONSTRAINT pk_stage_transition PRIMARY KEY (id),
    CONSTRAINT fk_stage_transition_run FOREIGN KEY (run_id) REFERENCES run (id),
    CONSTRAINT ck_stage_transition_outcome CHECK (outcome IN ('SUCCEEDED', 'FAILED', 'SKIPPED')),
    CONSTRAINT uq_stage_transition_run_seq UNIQUE (run_id, sequence_no)
);

CREATE INDEX ix_stage_transition_run_occurred
    ON stage_transition (run_id, occurred_at);

CREATE INDEX ix_run_status_heartbeat
    ON run (status, heartbeat_at);
