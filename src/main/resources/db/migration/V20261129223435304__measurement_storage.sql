-- Measurement storage for pool dispatch and A/B outcomes.
-- BARCAN-TAG-08: evidence baseline for scoring and weight calibration.
-- All timestamps are stored as UTC instants; durations in milliseconds.

-- Immutable record of a configuration version in force.
-- A window is only usable for calibration once complete = TRUE.
CREATE TABLE configuration_window (
    config_version   VARCHAR(64)  NOT NULL PRIMARY KEY,
    created_at       TIMESTAMP    NOT NULL,
    complete         BOOLEAN      NOT NULL DEFAULT FALSE,
    completed_at     TIMESTAMP    NULL,
    CONSTRAINT ck_configuration_window_complete_ts
        CHECK ((complete = FALSE AND completed_at IS NULL)
            OR (complete = TRUE  AND completed_at IS NOT NULL))
);

-- Stable identity for a unit of dispatched work. Requeues after worker
-- failure reuse the same task_identity so all attempts are linked.
CREATE TABLE dispatch_task (
    task_identity    VARCHAR(128) NOT NULL PRIMARY KEY,
    task_input_ref   VARCHAR(256) NOT NULL,
    created_at       TIMESTAMP    NOT NULL
);

-- One row per worker attempt at a task.
CREATE TABLE dispatch_attempt (
    attempt_id       BIGINT       NOT NULL PRIMARY KEY,
    task_identity    VARCHAR(128) NOT NULL,
    worker_id        VARCHAR(128) NOT NULL,
    outcome          VARCHAR(16)  NOT NULL,
    duration_ms      BIGINT       NOT NULL,
    config_version   VARCHAR(64)  NOT NULL,
    attempt_no       INTEGER      NOT NULL,
    started_at       TIMESTAMP    NOT NULL,
    finished_at      TIMESTAMP    NOT NULL,
    CONSTRAINT fk_dispatch_attempt_task
        FOREIGN KEY (task_identity) REFERENCES dispatch_task (task_identity),
    CONSTRAINT fk_dispatch_attempt_config
        FOREIGN KEY (config_version) REFERENCES configuration_window (config_version),
    CONSTRAINT ck_dispatch_attempt_outcome
        CHECK (outcome IN ('COMPLETED', 'FAILED')),
    CONSTRAINT ck_dispatch_attempt_duration
        CHECK (duration_ms >= 0),
    CONSTRAINT ck_dispatch_attempt_attempt_no
        CHECK (attempt_no >= 1),
    CONSTRAINT uq_dispatch_attempt_task_no
        UNIQUE (task_identity, attempt_no)
);

CREATE INDEX ix_dispatch_attempt_config
    ON dispatch_attempt (config_version);
CREATE INDEX ix_dispatch_attempt_task
    ON dispatch_attempt (task_identity);

-- Shadow A/B outcomes. Both arms of one run share correlation_id and the
-- identical task_input_ref, so arms are always comparable.
CREATE TABLE ab_arm_outcome (
    outcome_id       BIGINT       NOT NULL PRIMARY KEY,
    correlation_id   VARCHAR(128) NOT NULL,
    arm              VARCHAR(16)  NOT NULL,
    task_input_ref   VARCHAR(256) NOT NULL,
    worker_id        VARCHAR(128) NOT NULL,
    outcome          VARCHAR(16)  NOT NULL,
    duration_ms      BIGINT       NOT NULL,
    config_version   VARCHAR(64)  NOT NULL,
    recorded_at      TIMESTAMP    NOT NULL,
    CONSTRAINT fk_ab_arm_outcome_config
        FOREIGN KEY (config_version) REFERENCES configuration_window (config_version),
    CONSTRAINT ck_ab_arm_outcome_arm
        CHECK (arm IN ('A', 'B')),
    CONSTRAINT ck_ab_arm_outcome_outcome
        CHECK (outcome IN ('COMPLETED', 'FAILED')),
    CONSTRAINT ck_ab_arm_outcome_duration
        CHECK (duration_ms >= 0),
    CONSTRAINT uq_ab_arm_outcome_corr_arm
        UNIQUE (correlation_id, arm)
);

CREATE INDEX ix_ab_arm_outcome_config
    ON ab_arm_outcome (config_version);
CREATE INDEX ix_ab_arm_outcome_corr
    ON ab_arm_outcome (correlation_id);
