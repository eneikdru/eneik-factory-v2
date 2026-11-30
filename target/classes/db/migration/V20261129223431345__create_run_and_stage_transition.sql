-- Persist run and stage-transition history.
-- One authoritative history for resume, diagnosis and stall detection.

CREATE TABLE run (
    id              VARCHAR(64)  NOT NULL,
    status          VARCHAR(32)  NOT NULL,
    current_stage   VARCHAR(128),
    last_heartbeat  TIMESTAMP    NOT NULL,
    failure_reason  VARCHAR(512),
    created_at      TIMESTAMP    NOT NULL,
    updated_at      TIMESTAMP    NOT NULL,
    CONSTRAINT pk_run PRIMARY KEY (id),
    CONSTRAINT ck_run_status CHECK (status IN ('RUNNING', 'COMPLETED', 'FAILED'))
);

CREATE TABLE stage_transition (
    id            BIGINT       NOT NULL AUTO_INCREMENT,
    run_id        VARCHAR(64)  NOT NULL,
    stage         VARCHAR(128) NOT NULL,
    outcome       VARCHAR(32)  NOT NULL,
    duration_ms   BIGINT       NOT NULL,
    recorded_at   TIMESTAMP    NOT NULL,
    CONSTRAINT pk_stage_transition PRIMARY KEY (id),
    CONSTRAINT fk_stage_transition_run FOREIGN KEY (run_id) REFERENCES run (id),
    CONSTRAINT ck_stage_transition_outcome CHECK (outcome IN ('SUCCEEDED', 'FAILED')),
    CONSTRAINT ck_stage_transition_duration CHECK (duration_ms >= 0),
    -- A stage may be recorded as SUCCEEDED at most once per run, so a resumed
    -- run can never repeat a completed stage.
    CONSTRAINT uq_stage_transition_run_stage_outcome UNIQUE (run_id, stage, outcome)
);

CREATE INDEX ix_stage_transition_run_recorded
    ON stage_transition (run_id, recorded_at);

CREATE INDEX ix_run_status_heartbeat
    ON run (status, last_heartbeat);
