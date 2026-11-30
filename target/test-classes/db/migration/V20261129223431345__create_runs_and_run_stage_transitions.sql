-- Test-scope mirror of the production migration so focused schema tests can run
-- against an in-memory database without a live Postgres instance.
-- Kept byte-for-byte equivalent in structure to the production migration.

CREATE TABLE runs (
    id              UUID            NOT NULL,
    status          VARCHAR(32)     NOT NULL,
    current_stage   VARCHAR(128),
    last_successful_stage VARCHAR(128),
    failure_reason  VARCHAR(64),
    heartbeat_at    TIMESTAMPTZ     NOT NULL,
    created_at      TIMESTAMPTZ     NOT NULL DEFAULT now(),
    updated_at      TIMESTAMPTZ     NOT NULL DEFAULT now(),
    version         BIGINT          NOT NULL DEFAULT 0,
    CONSTRAINT pk_runs PRIMARY KEY (id),
    CONSTRAINT ck_runs_status CHECK (status IN ('PENDING', 'RUNNING', 'SUCCEEDED', 'FAILED', 'STALLED')),
    CONSTRAINT ck_runs_failure_reason CHECK (
        failure_reason IS NULL OR failure_reason IN ('STALL', 'ERROR', 'CANCELLED')
    ),
    CONSTRAINT ck_runs_version_non_negative CHECK (version >= 0)
);

CREATE INDEX ix_runs_status_heartbeat ON runs (status, heartbeat_at);

CREATE TABLE run_stage_transitions (
    id              UUID            NOT NULL,
    run_id          UUID            NOT NULL,
    stage           VARCHAR(128)    NOT NULL,
    attempt         INTEGER         NOT NULL,
    outcome         VARCHAR(32)     NOT NULL,
    duration_ms     BIGINT          NOT NULL,
    occurred_at     TIMESTAMPTZ     NOT NULL DEFAULT now(),
    CONSTRAINT pk_run_stage_transitions PRIMARY KEY (id),
    CONSTRAINT fk_run_stage_transitions_run FOREIGN KEY (run_id) REFERENCES runs (id) ON DELETE CASCADE,
    CONSTRAINT ck_run_stage_transitions_outcome CHECK (outcome IN ('SUCCEEDED', 'FAILED', 'SKIPPED')),
    CONSTRAINT ck_run_stage_transitions_attempt_positive CHECK (attempt >= 1),
    CONSTRAINT ck_run_stage_transitions_duration_non_negative CHECK (duration_ms >= 0),
    CONSTRAINT uq_run_stage_transitions_stage_attempt UNIQUE (run_id, stage, attempt)
);

CREATE INDEX ix_run_stage_transitions_run_occurred ON run_stage_transitions (run_id, occurred_at);
CREATE INDEX ix_run_stage_transitions_run_outcome ON run_stage_transitions (run_id, outcome);
