-- Run and stage-transition history: one authoritative, durable record used by
-- resume, diagnosis and stall detection.

CREATE TABLE run (
    id              UUID            NOT NULL,
    status          VARCHAR(32)     NOT NULL,
    current_stage   VARCHAR(128),
    last_successful_stage VARCHAR(128),
    failure_reason  VARCHAR(512),
    version         BIGINT          NOT NULL DEFAULT 0,
    heartbeat_at    TIMESTAMP WITH TIME ZONE,
    created_at      TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at      TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT pk_run PRIMARY KEY (id),
    CONSTRAINT ck_run_status CHECK (status IN ('PENDING', 'RUNNING', 'FAILED', 'COMPLETED')),
    CONSTRAINT ck_run_version_non_negative CHECK (version >= 0)
);

CREATE INDEX idx_run_status_heartbeat ON run (status, heartbeat_at);

CREATE TABLE run_stage_transition (
    id              BIGSERIAL       NOT NULL,
    run_id          UUID            NOT NULL,
    stage           VARCHAR(128)    NOT NULL,
    outcome         VARCHAR(32)     NOT NULL,
    duration_millis BIGINT          NOT NULL,
    attempt         INTEGER         NOT NULL DEFAULT 1,
    recorded_at     TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT pk_run_stage_transition PRIMARY KEY (id),
    CONSTRAINT fk_run_stage_transition_run FOREIGN KEY (run_id) REFERENCES run (id) ON DELETE CASCADE,
    CONSTRAINT ck_run_stage_transition_outcome CHECK (outcome IN ('SUCCEEDED', 'FAILED', 'SKIPPED')),
    CONSTRAINT ck_run_stage_transition_duration_non_negative CHECK (duration_millis >= 0),
    CONSTRAINT ck_run_stage_transition_attempt_positive CHECK (attempt >= 1),
    CONSTRAINT uq_run_stage_transition_success UNIQUE (run_id, stage, outcome)
);

CREATE INDEX idx_run_stage_transition_run_recorded ON run_stage_transition (run_id, recorded_at);
CREATE INDEX idx_run_stage_transition_run_outcome ON run_stage_transition (run_id, outcome);
