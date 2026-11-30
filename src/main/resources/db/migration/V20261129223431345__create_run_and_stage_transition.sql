-- Run and stage-transition history: the single authoritative record of what a run did.
-- Durable (WAL-backed transactional DDL), consistent (FK/CHECK/UNIQUE), and
-- compare-and-swap safe (monotonic version column on the run row).

CREATE TABLE orchestration_run (
    run_id            VARCHAR(64)  NOT NULL,
    status            VARCHAR(32)  NOT NULL,
    current_stage     VARCHAR(64),
    last_heartbeat_at TIMESTAMP WITH TIME ZONE,
    stall_reason      VARCHAR(255),
    version           BIGINT       NOT NULL DEFAULT 0,
    created_at        TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at        TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT pk_orchestration_run PRIMARY KEY (run_id),
    CONSTRAINT ck_orchestration_run_status
        CHECK (status IN ('PENDING', 'RUNNING', 'SUCCEEDED', 'FAILED', 'STALLED')),
    CONSTRAINT ck_orchestration_run_version_non_negative CHECK (version >= 0)
);

CREATE INDEX ix_orchestration_run_status ON orchestration_run (status);
CREATE INDEX ix_orchestration_run_heartbeat ON orchestration_run (last_heartbeat_at);

CREATE TABLE stage_transition (
    transition_id   BIGINT       NOT NULL AUTO_INCREMENT,
    run_id          VARCHAR(64)  NOT NULL,
    stage           VARCHAR(64)  NOT NULL,
    outcome         VARCHAR(32)  NOT NULL,
    duration_millis BIGINT       NOT NULL,
    sequence_no     BIGINT       NOT NULL,
    occurred_at     TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT pk_stage_transition PRIMARY KEY (transition_id),
    CONSTRAINT fk_stage_transition_run
        FOREIGN KEY (run_id) REFERENCES orchestration_run (run_id),
    CONSTRAINT ck_stage_transition_outcome
        CHECK (outcome IN ('SUCCEEDED', 'FAILED', 'SKIPPED', 'STALLED')),
    CONSTRAINT ck_stage_transition_duration_non_negative CHECK (duration_millis >= 0),
    CONSTRAINT ck_stage_transition_sequence_positive CHECK (sequence_no > 0),
    CONSTRAINT uq_stage_transition_run_sequence UNIQUE (run_id, sequence_no)
);

CREATE INDEX ix_stage_transition_run_stage ON stage_transition (run_id, stage);
CREATE INDEX ix_stage_transition_run_occurred ON stage_transition (run_id, occurred_at);
