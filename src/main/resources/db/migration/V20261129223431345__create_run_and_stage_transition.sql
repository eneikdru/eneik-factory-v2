-- Run and stage-transition persistence for durable resume, diagnosis and stall detection.
-- Single migration for this slice; no other version numbers are self-assigned.

CREATE TABLE run (
    id              VARCHAR(64)  NOT NULL,
    status          VARCHAR(16)  NOT NULL,
    current_stage   VARCHAR(64),
    last_heartbeat  TIMESTAMP WITH TIME ZONE,
    failure_reason  VARCHAR(512),
    created_at      TIMESTAMP WITH TIME ZONE NOT NULL,
    updated_at      TIMESTAMP WITH TIME ZONE NOT NULL,
    version         BIGINT       NOT NULL DEFAULT 0,
    CONSTRAINT pk_run PRIMARY KEY (id),
    CONSTRAINT ck_run_status CHECK (status IN ('RUNNING', 'FAILED', 'COMPLETED'))
);

CREATE TABLE stage_transition (
    id           BIGINT       NOT NULL,
    run_id       VARCHAR(64)  NOT NULL,
    stage        VARCHAR(64)  NOT NULL,
    outcome      VARCHAR(16)  NOT NULL,
    duration_ms  BIGINT       NOT NULL,
    recorded_at  TIMESTAMP WITH TIME ZONE NOT NULL,
    CONSTRAINT pk_stage_transition PRIMARY KEY (id),
    CONSTRAINT fk_stage_transition_run FOREIGN KEY (run_id) REFERENCES run (id),
    CONSTRAINT uq_stage_transition_run_stage UNIQUE (run_id, stage),
    CONSTRAINT ck_stage_transition_outcome CHECK (outcome IN ('SUCCEEDED', 'FAILED')),
    CONSTRAINT ck_stage_transition_duration CHECK (duration_ms >= 0)
);

CREATE INDEX ix_stage_transition_run_recorded
    ON stage_transition (run_id, recorded_at);

CREATE INDEX ix_run_status_heartbeat
    ON run (status, last_heartbeat);
