-- Run and stage-transition history for durable resume, diagnosis and stall detection.
-- Single authoritative history: every stage transition is one atomic row insert.

CREATE TABLE run (
    id              UUID            NOT NULL,
    status          VARCHAR(32)     NOT NULL,
    current_stage   VARCHAR(128),
    version         BIGINT          NOT NULL DEFAULT 0,
    started_at      TIMESTAMP WITH TIME ZONE NOT NULL,
    updated_at      TIMESTAMP WITH TIME ZONE NOT NULL,
    last_heartbeat_at TIMESTAMP WITH TIME ZONE,
    failure_reason  VARCHAR(512),
    CONSTRAINT pk_run PRIMARY KEY (id),
    CONSTRAINT ck_run_status CHECK (status IN ('PENDING', 'RUNNING', 'FAILED', 'COMPLETED', 'STALLED'))
);

CREATE INDEX ix_run_status_heartbeat ON run (status, last_heartbeat_at);

CREATE TABLE stage_transition (
    id              UUID            NOT NULL,
    run_id          UUID            NOT NULL,
    stage           VARCHAR(128)    NOT NULL,
    attempt         INTEGER         NOT NULL DEFAULT 1,
    outcome         VARCHAR(32)     NOT NULL,
    duration_millis BIGINT          NOT NULL,
    recorded_at     TIMESTAMP WITH TIME ZONE NOT NULL,
    CONSTRAINT pk_stage_transition PRIMARY KEY (id),
    CONSTRAINT fk_stage_transition_run FOREIGN KEY (run_id) REFERENCES run (id) ON DELETE CASCADE,
    CONSTRAINT ck_stage_transition_outcome CHECK (outcome IN ('SUCCEEDED', 'FAILED', 'SKIPPED')),
    CONSTRAINT ck_stage_transition_duration CHECK (duration_millis >= 0),
    CONSTRAINT uq_stage_transition_run_stage_attempt UNIQUE (run_id, stage, attempt)
);

CREATE INDEX ix_stage_transition_run_recorded ON stage_transition (run_id, recorded_at);
