-- Run and stage-transition history: single authoritative record for resume,
-- diagnosis and stall detection.

CREATE TABLE runs (
    id              VARCHAR(64)  NOT NULL,
    status          VARCHAR(32)  NOT NULL,
    current_stage   VARCHAR(128),
    last_successful_stage VARCHAR(128),
    failure_reason  VARCHAR(512),
    version         BIGINT       NOT NULL DEFAULT 0,
    created_at      TIMESTAMP    NOT NULL,
    updated_at      TIMESTAMP    NOT NULL,
    CONSTRAINT pk_runs PRIMARY KEY (id),
    CONSTRAINT ck_runs_status CHECK (status IN (
        'PENDING', 'RUNNING', 'STALLED', 'FAILED', 'COMPLETED', 'CANCELLED'
    )),
    CONSTRAINT ck_runs_version_non_negative CHECK (version >= 0)
);

CREATE TABLE stage_transitions (
    id              BIGINT       NOT NULL AUTO_INCREMENT,
    run_id          VARCHAR(64)  NOT NULL,
    stage           VARCHAR(128) NOT NULL,
    attempt         INT          NOT NULL DEFAULT 1,
    outcome         VARCHAR(32)  NOT NULL,
    duration_millis BIGINT       NOT NULL,
    detail          VARCHAR(1024),
    recorded_at     TIMESTAMP    NOT NULL,
    CONSTRAINT pk_stage_transitions PRIMARY KEY (id),
    CONSTRAINT fk_stage_transitions_run FOREIGN KEY (run_id)
        REFERENCES runs (id) ON DELETE CASCADE,
    CONSTRAINT uq_stage_transitions_run_stage_attempt
        UNIQUE (run_id, stage, attempt),
    CONSTRAINT ck_stage_transitions_outcome CHECK (outcome IN (
        'SUCCEEDED', 'FAILED', 'SKIPPED', 'CANCELLED'
    )),
    CONSTRAINT ck_stage_transitions_attempt_positive CHECK (attempt >= 1),
    CONSTRAINT ck_stage_transitions_duration_non_negative CHECK (duration_millis >= 0)
);

CREATE INDEX ix_stage_transitions_run_recorded
    ON stage_transitions (run_id, recorded_at);

CREATE INDEX ix_stage_transitions_outcome
    ON stage_transitions (outcome);

CREATE TABLE run_heartbeats (
    run_id          VARCHAR(64)  NOT NULL,
    last_heartbeat_at TIMESTAMP  NOT NULL,
    CONSTRAINT pk_run_heartbeats PRIMARY KEY (run_id),
    CONSTRAINT fk_run_heartbeats_run FOREIGN KEY (run_id)
        REFERENCES runs (id) ON DELETE CASCADE
);

CREATE INDEX ix_runs_status_updated
    ON runs (status, updated_at);
