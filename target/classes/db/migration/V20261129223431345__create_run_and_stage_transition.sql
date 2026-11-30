-- Run and stage-transition history for Factory 2.0 orchestration.
-- Single authoritative history: resume, diagnosis and stall detection all read from here.

CREATE TABLE run (
    id              VARCHAR(64)  NOT NULL,
    status          VARCHAR(32)  NOT NULL,
    current_stage   VARCHAR(64),
    last_heartbeat  TIMESTAMP    NOT NULL,
    created_at      TIMESTAMP    NOT NULL,
    updated_at      TIMESTAMP    NOT NULL,
    failure_reason  VARCHAR(512),
    version         BIGINT       NOT NULL DEFAULT 0,
    CONSTRAINT pk_run PRIMARY KEY (id),
    CONSTRAINT ck_run_status CHECK (status IN ('RUNNING', 'COMPLETED', 'FAILED'))
);

CREATE INDEX ix_run_status_heartbeat ON run (status, last_heartbeat);

CREATE TABLE stage_transition (
    id            BIGINT       NOT NULL AUTO_INCREMENT,
    run_id        VARCHAR(64)  NOT NULL,
    stage         VARCHAR(64)  NOT NULL,
    outcome       VARCHAR(32)  NOT NULL,
    duration_ms   BIGINT       NOT NULL,
    recorded_at   TIMESTAMP    NOT NULL,
    CONSTRAINT pk_stage_transition PRIMARY KEY (id),
    CONSTRAINT fk_stage_transition_run FOREIGN KEY (run_id) REFERENCES run (id),
    CONSTRAINT uq_stage_transition_run_stage UNIQUE (run_id, stage),
    CONSTRAINT ck_stage_transition_outcome CHECK (outcome IN ('SUCCEEDED', 'FAILED', 'SKIPPED')),
    CONSTRAINT ck_stage_transition_duration CHECK (duration_ms >= 0)
);

CREATE INDEX ix_stage_transition_run_recorded ON stage_transition (run_id, recorded_at);
