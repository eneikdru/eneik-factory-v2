-- Orchestration run state machine persistence.
-- Tables are new in this branch; no prior migration defines them.

CREATE TABLE orchestration_run (
    id          VARCHAR(64)  NOT NULL PRIMARY KEY,
    status      VARCHAR(16)  NOT NULL,
    created_at  TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at  TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE orchestration_stage_attempt (
    id             BIGINT       NOT NULL AUTO_INCREMENT PRIMARY KEY,
    run_id         VARCHAR(64)  NOT NULL,
    stage_name     VARCHAR(128) NOT NULL,
    attempt_number INT          NOT NULL,
    succeeded      BOOLEAN      NOT NULL,
    failure_reason VARCHAR(512) NULL,
    created_at     TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT fk_stage_attempt_run FOREIGN KEY (run_id) REFERENCES orchestration_run (id)
);

CREATE INDEX idx_stage_attempt_run ON orchestration_stage_attempt (run_id);
