-- Run and stage-transition history.
-- One authoritative record of every run and every stage transition, so that
-- resume, diagnosis and stall detection all read from the same history.

CREATE TABLE run (
    id              VARCHAR(64)  NOT NULL,
    status          VARCHAR(32)  NOT NULL,
    current_stage   VARCHAR(128),
    last_heartbeat_at TIMESTAMP WITH TIME ZONE,
    failure_reason  VARCHAR(64),
    version         BIGINT       NOT NULL DEFAULT 0,
    created_at      TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at      TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT pk_run PRIMARY KEY (id),
    CONSTRAINT ck_run_status CHECK (status IN ('PENDING', 'RUNNING', 'COMPLETED', 'FAILED')),
    CONSTRAINT ck_run_failure_reason CHECK (
        (status = 'FAILED' AND failure_reason IS NOT NULL)
        OR (status <> 'FAILED' AND failure_reason IS NULL)
    )
);

CREATE INDEX ix_run_status_heartbeat ON run (status, last_heartbeat_at);

CREATE TABLE stage_transition (
    id           BIGINT       NOT NULL AUTO_INCREMENT,
    run_id       VARCHAR(64)  NOT NULL,
    stage        VARCHAR(128) NOT NULL,
    outcome      VARCHAR(32)  NOT NULL,
    duration_ms  BIGINT       NOT NULL,
    recorded_at  TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT pk_stage_transition PRIMARY KEY (id),
    CONSTRAINT fk_stage_transition_run FOREIGN KEY (run_id) REFERENCES run (id),
    CONSTRAINT ck_stage_transition_outcome CHECK (outcome IN ('SUCCEEDED', 'FAILED', 'SKIPPED')),
    CONSTRAINT ck_stage_transition_duration CHECK (duration_ms >= 0),
    CONSTRAINT uq_stage_transition_run_stage UNIQUE (run_id, stage)
);

CREATE INDEX ix_stage_transition_run_recorded ON stage_transition (run_id, recorded_at);
