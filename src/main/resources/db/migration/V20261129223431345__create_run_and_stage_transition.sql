-- Run persistence: authoritative history for resume, diagnosis and stall detection.
-- Single migration for this slice; no prior migration defines these tables.

CREATE TABLE run (
    id                  VARCHAR(64)  NOT NULL,
    status              VARCHAR(32)  NOT NULL,
    current_stage       VARCHAR(64),
    last_success_stage  VARCHAR(64),
    stall_reason        VARCHAR(255),
    version             BIGINT       NOT NULL DEFAULT 0,
    heartbeat_at        TIMESTAMP WITH TIME ZONE,
    created_at          TIMESTAMP WITH TIME ZONE NOT NULL,
    updated_at          TIMESTAMP WITH TIME ZONE NOT NULL,
    CONSTRAINT pk_run PRIMARY KEY (id),
    CONSTRAINT ck_run_status CHECK (status IN ('RUNNING', 'COMPLETED', 'FAILED', 'STALLED'))
);

CREATE TABLE stage_transition (
    id            BIGINT       NOT NULL,
    run_id        VARCHAR(64)  NOT NULL,
    stage         VARCHAR(64)  NOT NULL,
    outcome       VARCHAR(32)  NOT NULL,
    duration_ms   BIGINT       NOT NULL,
    sequence_no   INTEGER      NOT NULL,
    recorded_at   TIMESTAMP WITH TIME ZONE NOT NULL,
    CONSTRAINT pk_stage_transition PRIMARY KEY (id),
    CONSTRAINT fk_stage_transition_run FOREIGN KEY (run_id) REFERENCES run (id),
    CONSTRAINT ck_stage_transition_outcome CHECK (outcome IN ('SUCCEEDED', 'FAILED', 'SKIPPED')),
    CONSTRAINT ck_stage_transition_duration CHECK (duration_ms >= 0),
    CONSTRAINT uq_stage_transition_run_sequence UNIQUE (run_id, sequence_no)
);

CREATE INDEX ix_stage_transition_run_recorded
    ON stage_transition (run_id, recorded_at);

CREATE INDEX ix_run_status_heartbeat
    ON run (status, heartbeat_at);

CREATE SEQUENCE stage_transition_id_seq START WITH 1 INCREMENT BY 1;
