-- Run and stage-transition history.
-- One authoritative history for resume, diagnosis and stall detection.

CREATE TABLE run (
    id                   UUID         NOT NULL,
    status               VARCHAR(32)  NOT NULL,
    last_completed_stage VARCHAR(128),
    last_heartbeat_at    TIMESTAMP    NOT NULL,
    failure_reason       VARCHAR(512),
    created_at           TIMESTAMP    NOT NULL,
    CONSTRAINT pk_run PRIMARY KEY (id),
    CONSTRAINT ck_run_status CHECK (status IN ('RUNNING', 'COMPLETED', 'FAILED', 'STALLED'))
);

CREATE INDEX ix_run_status_heartbeat ON run (status, last_heartbeat_at);

CREATE TABLE stage_transition (
    id              UUID         NOT NULL,
    run_id          UUID         NOT NULL,
    stage           VARCHAR(128) NOT NULL,
    outcome         VARCHAR(32)  NOT NULL,
    duration_millis BIGINT       NOT NULL,
    recorded_at     TIMESTAMP    NOT NULL,
    CONSTRAINT pk_stage_transition PRIMARY KEY (id),
    CONSTRAINT fk_stage_transition_run FOREIGN KEY (run_id) REFERENCES run (id),
    CONSTRAINT ck_stage_transition_outcome CHECK (outcome IN ('SUCCEEDED', 'FAILED'))
);

CREATE INDEX ix_stage_transition_run_recorded ON stage_transition (run_id, recorded_at);
