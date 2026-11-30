-- Measurement evidence storage: pool dispatch attempts and Shadow A/B run arms.
-- Additive, non-destructive migration. No existing table is re-created.

CREATE TABLE dispatch_attempt (
    id                  BIGSERIAL    PRIMARY KEY,
    task_identity       VARCHAR(128) NOT NULL,
    attempt_number      INTEGER      NOT NULL,
    correlation_id      VARCHAR(128) NOT NULL,
    worker_id           VARCHAR(128) NOT NULL,
    outcome             VARCHAR(32)  NOT NULL,
    duration_ms         BIGINT       NOT NULL,
    config_version      VARCHAR(64)  NOT NULL,
    config_window_start TIMESTAMPTZ  NOT NULL,
    config_window_end   TIMESTAMPTZ  NULL,
    task_input_ref      VARCHAR(256) NOT NULL,
    started_at          TIMESTAMPTZ  NOT NULL,
    finished_at         TIMESTAMPTZ  NULL,
    CONSTRAINT dispatch_attempt_outcome_chk
        CHECK (outcome IN ('completed', 'failed', 'requeued', 'cancelled')),
    CONSTRAINT dispatch_attempt_duration_chk
        CHECK (duration_ms >= 0),
    CONSTRAINT dispatch_attempt_attempt_number_chk
        CHECK (attempt_number >= 1),
    CONSTRAINT dispatch_attempt_window_chk
        CHECK (config_window_end IS NULL OR config_window_end >= config_window_start),
    CONSTRAINT dispatch_attempt_identity_attempt_uniq
        UNIQUE (task_identity, attempt_number)
);

CREATE INDEX dispatch_attempt_task_identity_idx
    ON dispatch_attempt (task_identity);

CREATE INDEX dispatch_attempt_correlation_idx
    ON dispatch_attempt (correlation_id);

CREATE INDEX dispatch_attempt_config_window_idx
    ON dispatch_attempt (config_version, config_window_start, config_window_end);

CREATE TABLE ab_run_arm (
    id                  BIGSERIAL    PRIMARY KEY,
    correlation_id      VARCHAR(128) NOT NULL,
    arm                 VARCHAR(16)  NOT NULL,
    task_input_ref      VARCHAR(256) NOT NULL,
    dispatch_attempt_id BIGINT       NULL,
    outcome             VARCHAR(32)  NOT NULL,
    duration_ms         BIGINT       NOT NULL,
    config_version      VARCHAR(64)  NOT NULL,
    config_window_start TIMESTAMPTZ  NOT NULL,
    config_window_end   TIMESTAMPTZ  NULL,
    recorded_at         TIMESTAMPTZ  NOT NULL,
    CONSTRAINT ab_run_arm_arm_chk
        CHECK (arm IN ('control', 'treatment')),
    CONSTRAINT ab_run_arm_outcome_chk
        CHECK (outcome IN ('completed', 'failed', 'requeued', 'cancelled')),
    CONSTRAINT ab_run_arm_duration_chk
        CHECK (duration_ms >= 0),
    CONSTRAINT ab_run_arm_window_chk
        CHECK (config_window_end IS NULL OR config_window_end >= config_window_start),
    CONSTRAINT ab_run_arm_correlation_arm_uniq
        UNIQUE (correlation_id, arm),
    CONSTRAINT ab_run_arm_dispatch_attempt_fk
        FOREIGN KEY (dispatch_attempt_id) REFERENCES dispatch_attempt (id)
);

CREATE INDEX ab_run_arm_correlation_idx
    ON ab_run_arm (correlation_id);

CREATE INDEX ab_run_arm_task_input_ref_idx
    ON ab_run_arm (task_input_ref);

CREATE INDEX ab_run_arm_config_window_idx
    ON ab_run_arm (config_version, config_window_start, config_window_end);
