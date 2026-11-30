-- Run and stage-transition history: one authoritative, append-only record of
-- every stage transition of every run. Resume, diagnosis and stall detection
-- all read from this table.

CREATE TABLE run (
    run_id            VARCHAR(64)  NOT NULL,
    status            VARCHAR(32)  NOT NULL,
    current_stage     VARCHAR(128),
    last_heartbeat_at TIMESTAMP    NOT NULL,
    started_at        TIMESTAMP    NOT NULL,
    finished_at       TIMESTAMP,
    failure_reason    VARCHAR(512),
    version           BIGINT       NOT NULL DEFAULT 0,
    CONSTRAINT pk_run PRIMARY KEY (run_id),
    CONSTRAINT ck_run_status CHECK (status IN ('RUNNING', 'COMPLETED', 'FAILED', 'STALLED'))
);

CREATE TABLE run_stage_transition (
    transition_id  BIGINT       NOT NULL AUTO_INCREMENT,
    run_id         VARCHAR(64)  NOT NULL,
    stage          VARCHAR(128) NOT NULL,
    outcome        VARCHAR(32)  NOT NULL,
    duration_ms    BIGINT       NOT NULL,
    recorded_at    TIMESTAMP    NOT NULL,
    CONSTRAINT pk_run_stage_transition PRIMARY KEY (transition_id),
    CONSTRAINT fk_run_stage_transition_run FOREIGN KEY (run_id) REFERENCES run (run_id),
    CONSTRAINT ck_run_stage_transition_outcome CHECK (outcome IN ('SUCCEEDED', 'FAILED', 'SKIPPED')),
    CONSTRAINT ck_run_stage_transition_duration CHECK (duration_ms >= 0),
    -- Compare-and-swap guard: a stage may be recorded at most once per run, so a
    -- concurrent second writer cannot silently overwrite the first one's row.
    CONSTRAINT uq_run_stage_transition_run_stage UNIQUE (run_id, stage)
);

CREATE INDEX ix_run_stage_transition_run_recorded
    ON run_stage_transition (run_id, recorded_at);

CREATE INDEX ix_run_status_heartbeat
    ON run (status, last_heartbeat_at);
