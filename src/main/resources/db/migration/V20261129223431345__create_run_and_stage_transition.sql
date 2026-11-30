-- Run and stage-transition history for durable resume, diagnosis and stall detection.
-- Single migration; tables are new in this slice.

CREATE TABLE run (
    id                    UUID         NOT NULL,
    status                VARCHAR(32)  NOT NULL,
    current_stage         VARCHAR(128),
    last_successful_stage VARCHAR(128),
    failure_reason        VARCHAR(512),
    last_heartbeat_at     TIMESTAMP,
    created_at            TIMESTAMP    NOT NULL,
    updated_at            TIMESTAMP    NOT NULL,
    version               BIGINT       NOT NULL DEFAULT 0,
    CONSTRAINT pk_run PRIMARY KEY (id),
    CONSTRAINT ck_run_status CHECK (status IN ('RUNNING', 'COMPLETED', 'FAILED'))
);

CREATE INDEX ix_run_status_heartbeat ON run (status, last_heartbeat_at);

CREATE TABLE stage_transition (
    id              UUID         NOT NULL,
    run_id          UUID         NOT NULL,
    sequence        BIGINT       NOT NULL,
    stage           VARCHAR(128) NOT NULL,
    outcome         VARCHAR(32)  NOT NULL,
    duration_millis BIGINT       NOT NULL,
    recorded_at     TIMESTAMP    NOT NULL,
    CONSTRAINT pk_stage_transition PRIMARY KEY (id),
    CONSTRAINT fk_stage_transition_run FOREIGN KEY (run_id) REFERENCES run (id),
    CONSTRAINT uq_stage_transition_run_sequence UNIQUE (run_id, sequence),
    CONSTRAINT ck_stage_transition_outcome CHECK (outcome IN ('SUCCESS', 'FAILURE'))
);

CREATE INDEX ix_stage_transition_run ON stage_transition (run_id, sequence);
