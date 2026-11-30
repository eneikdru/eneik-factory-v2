-- Run and stage-transition history for durable resume, diagnosis and stall detection.
-- BARCAN-TAG-08: single authoritative history; append-only transitions; CAS on run.version.

CREATE TABLE run (
    id                UUID         NOT NULL,
    status            VARCHAR(32)  NOT NULL,
    current_stage     VARCHAR(128),
    last_heartbeat_at TIMESTAMPTZ  NOT NULL,
    stall_timeout_ms  BIGINT       NOT NULL,
    failure_reason    VARCHAR(64),
    version           BIGINT       NOT NULL DEFAULT 0,
    created_at        TIMESTAMPTZ  NOT NULL DEFAULT now(),
    updated_at        TIMESTAMPTZ  NOT NULL DEFAULT now(),
    CONSTRAINT pk_run PRIMARY KEY (id),
    CONSTRAINT ck_run_status CHECK (status IN ('PENDING', 'RUNNING', 'FAILED', 'COMPLETED')),
    CONSTRAINT ck_run_stall_timeout_positive CHECK (stall_timeout_ms > 0),
    CONSTRAINT ck_run_version_non_negative CHECK (version >= 0)
);

CREATE INDEX ix_run_status_heartbeat ON run (status, last_heartbeat_at);

CREATE TABLE stage_transition (
    id           BIGSERIAL    NOT NULL,
    run_id       UUID         NOT NULL,
    stage        VARCHAR(128) NOT NULL,
    outcome      VARCHAR(32)  NOT NULL,
    duration_ms  BIGINT       NOT NULL,
    occurred_at  TIMESTAMPTZ  NOT NULL DEFAULT now(),
    CONSTRAINT pk_stage_transition PRIMARY KEY (id),
    CONSTRAINT fk_stage_transition_run FOREIGN KEY (run_id) REFERENCES run (id) ON DELETE CASCADE,
    CONSTRAINT ck_stage_transition_outcome CHECK (outcome IN ('SUCCEEDED', 'FAILED', 'SKIPPED')),
    CONSTRAINT ck_stage_transition_duration_non_negative CHECK (duration_ms >= 0)
);

-- Resume reads the latest successful stage for a run; ordering is by insertion sequence.
CREATE INDEX ix_stage_transition_run_id_id ON stage_transition (run_id, id);
CREATE INDEX ix_stage_transition_run_outcome ON stage_transition (run_id, outcome, id);
