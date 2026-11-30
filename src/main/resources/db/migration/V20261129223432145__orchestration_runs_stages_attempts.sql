-- Orchestration engine persistence: runs, stage executions, stage attempts.
-- Single migration for this slice.

CREATE TABLE orchestration_run (
    id              VARCHAR(36)  NOT NULL,
    status          VARCHAR(32)  NOT NULL,
    failure_reason  VARCHAR(1024),
    created_at      TIMESTAMP    NOT NULL,
    updated_at      TIMESTAMP    NOT NULL,
    CONSTRAINT pk_orchestration_run PRIMARY KEY (id)
);

CREATE TABLE stage_execution (
    id              VARCHAR(36)  NOT NULL,
    run_id          VARCHAR(36)  NOT NULL,
    stage_name      VARCHAR(128) NOT NULL,
    status          VARCHAR(32)  NOT NULL,
    max_attempts    INTEGER      NOT NULL,
    attempt_count   INTEGER      NOT NULL DEFAULT 0,
    created_at      TIMESTAMP    NOT NULL,
    updated_at      TIMESTAMP    NOT NULL,
    CONSTRAINT pk_stage_execution PRIMARY KEY (id),
    CONSTRAINT fk_stage_execution_run FOREIGN KEY (run_id) REFERENCES orchestration_run (id)
);

CREATE INDEX idx_stage_execution_run_id ON stage_execution (run_id);

CREATE TABLE stage_attempt (
    id                  VARCHAR(36)  NOT NULL,
    stage_execution_id  VARCHAR(36)  NOT NULL,
    attempt_number      INTEGER      NOT NULL,
    outcome             VARCHAR(32)  NOT NULL,
    detail              VARCHAR(1024),
    recorded_at         TIMESTAMP    NOT NULL,
    CONSTRAINT pk_stage_attempt PRIMARY KEY (id),
    CONSTRAINT fk_stage_attempt_execution FOREIGN KEY (stage_execution_id)
        REFERENCES stage_execution (id),
    CONSTRAINT uq_stage_attempt_number UNIQUE (stage_execution_id, attempt_number)
);

CREATE INDEX idx_stage_attempt_execution_id ON stage_attempt (stage_execution_id);
