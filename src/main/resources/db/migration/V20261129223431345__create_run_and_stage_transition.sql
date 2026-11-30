-- Run and stage-transition history: one authoritative durable record of every
-- run lifecycle transition and every stage completion, used by resume,
-- diagnosis and stall detection.

CREATE TABLE IF NOT EXISTS run_transition (
    id                BIGSERIAL    PRIMARY KEY,
    run_id            VARCHAR(64)  NOT NULL,
    sequence_no       INTEGER      NOT NULL,
    from_status       VARCHAR(32)  NOT NULL,
    to_status         VARCHAR(32)  NOT NULL,
    reason            VARCHAR(512),
    occurred_at       TIMESTAMPTZ  NOT NULL DEFAULT now(),
    CONSTRAINT uq_run_transition_sequence UNIQUE (run_id, sequence_no),
    CONSTRAINT ck_run_transition_sequence_positive CHECK (sequence_no > 0)
);

CREATE INDEX IF NOT EXISTS ix_run_transition_run_occurred
    ON run_transition (run_id, occurred_at DESC);

CREATE TABLE IF NOT EXISTS stage_transition (
    id                BIGSERIAL    PRIMARY KEY,
    run_id            VARCHAR(64)  NOT NULL,
    stage             VARCHAR(64)  NOT NULL,
    attempt_no        INTEGER      NOT NULL,
    outcome           VARCHAR(32)  NOT NULL,
    duration_millis   BIGINT       NOT NULL,
    started_at        TIMESTAMPTZ  NOT NULL,
    finished_at       TIMESTAMPTZ  NOT NULL,
    CONSTRAINT uq_stage_transition_attempt UNIQUE (run_id, stage, attempt_no),
    CONSTRAINT ck_stage_transition_attempt_positive CHECK (attempt_no > 0),
    CONSTRAINT ck_stage_transition_duration_non_negative CHECK (duration_millis >= 0),
    CONSTRAINT ck_stage_transition_finished_after_started CHECK (finished_at >= started_at)
);

CREATE INDEX IF NOT EXISTS ix_stage_transition_run_stage
    ON stage_transition (run_id, stage, attempt_no DESC);

CREATE TABLE IF NOT EXISTS run_heartbeat (
    run_id            VARCHAR(64)  PRIMARY KEY,
    version           BIGINT       NOT NULL DEFAULT 0,
    last_heartbeat_at TIMESTAMPTZ  NOT NULL,
    CONSTRAINT ck_run_heartbeat_version_non_negative CHECK (version >= 0)
);

CREATE INDEX IF NOT EXISTS ix_run_heartbeat_last_heartbeat
    ON run_heartbeat (last_heartbeat_at);
