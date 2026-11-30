-- Persist run and stage-transition history for the factory runtime.
-- Single authoritative history used by resume, diagnosis and stall detection.

CREATE TABLE factory_run (
    id              VARCHAR(64)  NOT NULL,
    status          VARCHAR(32)  NOT NULL,
    current_stage   VARCHAR(128),
    version         BIGINT       NOT NULL DEFAULT 0,
    last_heartbeat  TIMESTAMP    NOT NULL,
    failure_reason  VARCHAR(512),
    created_at      TIMESTAMP    NOT NULL,
    updated_at      TIMESTAMP    NOT NULL,
    CONSTRAINT pk_factory_run PRIMARY KEY (id),
    CONSTRAINT ck_factory_run_status CHECK (status IN ('RUNNING', 'COMPLETED', 'FAILED', 'STALLED'))
);

CREATE TABLE factory_stage_transition (
    id           BIGINT       NOT NULL AUTO_INCREMENT,
    run_id       VARCHAR(64)  NOT NULL,
    stage        VARCHAR(128) NOT NULL,
    outcome      VARCHAR(32)  NOT NULL,
    duration_ms  BIGINT       NOT NULL,
    recorded_at  TIMESTAMP    NOT NULL,
    CONSTRAINT pk_factory_stage_transition PRIMARY KEY (id),
    CONSTRAINT fk_stage_transition_run FOREIGN KEY (run_id) REFERENCES factory_run (id),
    CONSTRAINT uq_stage_transition_run_stage UNIQUE (run_id, stage),
    CONSTRAINT ck_stage_transition_outcome CHECK (outcome IN ('SUCCEEDED', 'FAILED', 'SKIPPED')),
    CONSTRAINT ck_stage_transition_duration CHECK (duration_ms >= 0)
);

CREATE INDEX ix_stage_transition_run_recorded
    ON factory_stage_transition (run_id, recorded_at);

CREATE INDEX ix_factory_run_status_heartbeat
    ON factory_run (status, last_heartbeat);
