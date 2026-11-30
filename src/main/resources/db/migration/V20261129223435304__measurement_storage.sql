-- Measurement storage for pool dispatch and Shadow A/B evidence.
-- BARCAN-TAG-08: every dispatch attempt and A/B outcome is stored with the
-- configuration version in force, so scoring and calibration operate on
-- evidence rather than impressions.

-- Stable task identity: one row per logical task, shared by all attempts
-- (including requeues after worker failure on a different worker).
CREATE TABLE task_identity (
    task_id          VARCHAR(64)  NOT NULL,
    input_ref        VARCHAR(255) NOT NULL,
    created_at       TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT pk_task_identity PRIMARY KEY (task_id)
);

-- One row per worker attempt on a task. Immutable once written; outcome is
-- terminal and cannot be silently rewritten by a plain read-then-save.
CREATE TABLE dispatch_attempt (
    attempt_id           BIGINT       NOT NULL AUTO_INCREMENT,
    task_id              VARCHAR(64)  NOT NULL,
    worker_id            VARCHAR(128) NOT NULL,
    duration_ms          BIGINT       NOT NULL,
    outcome              VARCHAR(16)  NOT NULL,
    configuration_version VARCHAR(64) NOT NULL,
    attempt_no           INT          NOT NULL,
    created_at           TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT pk_dispatch_attempt PRIMARY KEY (attempt_id),
    CONSTRAINT fk_dispatch_attempt_task
        FOREIGN KEY (task_id) REFERENCES task_identity (task_id),
    CONSTRAINT uq_dispatch_attempt_task_no UNIQUE (task_id, attempt_no),
    CONSTRAINT ck_dispatch_attempt_outcome
        CHECK (outcome IN ('COMPLETED', 'FAILED')),
    CONSTRAINT ck_dispatch_attempt_duration
        CHECK (duration_ms >= 0),
    CONSTRAINT ck_dispatch_attempt_no
        CHECK (attempt_no >= 1)
);

CREATE INDEX ix_dispatch_attempt_config
    ON dispatch_attempt (configuration_version, created_at);

-- Shadow A/B arms: both arms of one run share a correlation id and the
-- identical task input reference.
CREATE TABLE ab_run (
    ab_run_id            BIGINT       NOT NULL AUTO_INCREMENT,
    correlation_id       VARCHAR(64)  NOT NULL,
    arm                  VARCHAR(8)   NOT NULL,
    task_id              VARCHAR(64)  NOT NULL,
    input_ref            VARCHAR(255) NOT NULL,
    worker_id            VARCHAR(128) NOT NULL,
    duration_ms          BIGINT       NOT NULL,
    outcome              VARCHAR(16)  NOT NULL,
    configuration_version VARCHAR(64) NOT NULL,
    created_at           TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT pk_ab_run PRIMARY KEY (ab_run_id),
    CONSTRAINT fk_ab_run_task
        FOREIGN KEY (task_id) REFERENCES task_identity (task_id),
    CONSTRAINT uq_ab_run_correlation_arm UNIQUE (correlation_id, arm),
    CONSTRAINT ck_ab_run_arm CHECK (arm IN ('A', 'B')),
    CONSTRAINT ck_ab_run_outcome CHECK (outcome IN ('COMPLETED', 'FAILED')),
    CONSTRAINT ck_ab_run_duration CHECK (duration_ms >= 0)
);

CREATE INDEX ix_ab_run_correlation ON ab_run (correlation_id);
CREATE INDEX ix_ab_run_config ON ab_run (configuration_version, created_at);

-- Complete configuration windows. Calibration queries must only read evidence
-- whose created_at falls inside a window marked complete.
CREATE TABLE configuration_window (
    configuration_version VARCHAR(64) NOT NULL,
    window_start          TIMESTAMP   NOT NULL,
    window_end            TIMESTAMP   NOT NULL,
    is_complete           BOOLEAN     NOT NULL DEFAULT FALSE,
    CONSTRAINT pk_configuration_window PRIMARY KEY (configuration_version),
    CONSTRAINT ck_configuration_window_order
        CHECK (window_end > window_start)
);
