-- Run and stage-transition history for the orchestration slice.
-- One authoritative durable history: resume, diagnosis and stall detection all read from here.

CREATE TABLE orchestration_run (
    run_id                VARCHAR(64)  NOT NULL,
    status                VARCHAR(32)  NOT NULL,
    current_stage         VARCHAR(64),
    last_successful_stage VARCHAR(64),
    version               BIGINT       NOT NULL DEFAULT 0,
    started_at            TIMESTAMP WITH TIME ZONE NOT NULL,
    updated_at            TIMESTAMP WITH TIME ZONE NOT NULL,
    last_heartbeat_at     TIMESTAMP WITH TIME ZONE,
    stall_reason          VARCHAR(512),
    CONSTRAINT pk_orchestration_run PRIMARY KEY (run_id),
    CONSTRAINT ck_orchestration_run_status
        CHECK (status IN ('PENDING', 'RUNNING', 'SUCCEEDED', 'FAILED', 'STALLED', 'CANCELLED')),
    CONSTRAINT ck_orchestration_run_version_non_negative CHECK (version >= 0)
);

CREATE INDEX ix_orchestration_run_status_heartbeat
    ON orchestration_run (status, last_heartbeat_at);

CREATE TABLE stage_transition (
    transition_id  BIGINT       NOT NULL AUTO_INCREMENT,
    run_id         VARCHAR(64)  NOT NULL,
    stage          VARCHAR(64)  NOT NULL,
    attempt        INTEGER      NOT NULL,
    outcome        VARCHAR(32)  NOT NULL,
    duration_millis BIGINT      NOT NULL,
    recorded_at    TIMESTAMP WITH TIME ZONE NOT NULL,
    CONSTRAINT pk_stage_transition PRIMARY KEY (transition_id),
    CONSTRAINT fk_stage_transition_run
        FOREIGN KEY (run_id) REFERENCES orchestration_run (run_id),
    CONSTRAINT uq_stage_transition_run_stage_attempt UNIQUE (run_id, stage, attempt),
    CONSTRAINT ck_stage_transition_outcome
        CHECK (outcome IN ('SUCCEEDED', 'FAILED', 'SKIPPED', 'ABORTED')),
    CONSTRAINT ck_stage_transition_attempt_positive CHECK (attempt >= 1),
    CONSTRAINT ck_stage_transition_duration_non_negative CHECK (duration_millis >= 0)
);

CREATE INDEX ix_stage_transition_run_recorded
    ON stage_transition (run_id, recorded_at);

CREATE TABLE run_heartbeat (
    heartbeat_id   BIGINT       NOT NULL AUTO_INCREMENT,
    run_id         VARCHAR(64)  NOT NULL,
    stage          VARCHAR(64),
    observed_at    TIMESTAMP WITH TIME ZONE NOT NULL,
    CONSTRAINT pk_run_heartbeat PRIMARY KEY (heartbeat_id),
    CONSTRAINT fk_run_heartbeat_run
        FOREIGN KEY (run_id) REFERENCES orchestration_run (run_id)
);

CREATE INDEX ix_run_heartbeat_run_observed
    ON run_heartbeat (run_id, observed_at);
