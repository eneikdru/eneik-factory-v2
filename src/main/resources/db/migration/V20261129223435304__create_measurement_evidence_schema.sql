-- Measurement evidence schema: pool dispatch attempts and Shadow A/B arm outcomes.
-- Every record carries the configuration version in force so calibration can
-- restrict to complete configuration windows.

CREATE TABLE IF NOT EXISTS dispatch_attempt (
    id                  BIGSERIAL PRIMARY KEY,
    correlation_id      VARCHAR(128) NOT NULL,
    task_identity       VARCHAR(128) NOT NULL,
    attempt_no          INTEGER      NOT NULL,
    worker_id           VARCHAR(128) NOT NULL,
    duration_millis     BIGINT       NOT NULL,
    outcome             VARCHAR(32)  NOT NULL,
    config_version      VARCHAR(64)  NOT NULL,
    config_window_start TIMESTAMPTZ  NOT NULL,
    config_window_end   TIMESTAMPTZ,
    recorded_at         TIMESTAMPTZ  NOT NULL DEFAULT now(),
    CONSTRAINT uq_dispatch_attempt_task_attempt UNIQUE (task_identity, attempt_no),
    CONSTRAINT ck_dispatch_attempt_outcome
        CHECK (outcome IN ('SUCCEEDED', 'FAILED', 'REQUEUED', 'CANCELLED')),
    CONSTRAINT ck_dispatch_attempt_duration CHECK (duration_millis >= 0),
    CONSTRAINT ck_dispatch_attempt_attempt_no CHECK (attempt_no >= 1)
);

CREATE INDEX IF NOT EXISTS ix_dispatch_attempt_correlation
    ON dispatch_attempt (correlation_id);
CREATE INDEX IF NOT EXISTS ix_dispatch_attempt_task_identity
    ON dispatch_attempt (task_identity);
CREATE INDEX IF NOT EXISTS ix_dispatch_attempt_config_window
    ON dispatch_attempt (config_version, config_window_start, config_window_end);

CREATE TABLE IF NOT EXISTS ab_arm_outcome (
    id                  BIGSERIAL PRIMARY KEY,
    correlation_id      VARCHAR(128) NOT NULL,
    arm                 VARCHAR(16)  NOT NULL,
    task_input_ref      VARCHAR(256) NOT NULL,
    worker_id           VARCHAR(128) NOT NULL,
    duration_millis     BIGINT       NOT NULL,
    outcome             VARCHAR(32)  NOT NULL,
    config_version      VARCHAR(64)  NOT NULL,
    config_window_start TIMESTAMPTZ  NOT NULL,
    config_window_end   TIMESTAMPTZ,
    recorded_at         TIMESTAMPTZ  NOT NULL DEFAULT now(),
    CONSTRAINT uq_ab_arm_outcome_correlation_arm UNIQUE (correlation_id, arm),
    CONSTRAINT ck_ab_arm_outcome_arm CHECK (arm IN ('CONTROL', 'TREATMENT')),
    CONSTRAINT ck_ab_arm_outcome_outcome
        CHECK (outcome IN ('SUCCEEDED', 'FAILED', 'CANCELLED')),
    CONSTRAINT ck_ab_arm_outcome_duration CHECK (duration_millis >= 0)
);

CREATE INDEX IF NOT EXISTS ix_ab_arm_outcome_correlation
    ON ab_arm_outcome (correlation_id);
CREATE INDEX IF NOT EXISTS ix_ab_arm_outcome_config_window
    ON ab_arm_outcome (config_version, config_window_start, config_window_end);

CREATE TABLE IF NOT EXISTS task_identity_link (
    id                  BIGSERIAL PRIMARY KEY,
    task_identity       VARCHAR(128) NOT NULL,
    correlation_id      VARCHAR(128) NOT NULL,
    attempt_no          INTEGER      NOT NULL,
    linked_at           TIMESTAMPTZ  NOT NULL DEFAULT now(),
    CONSTRAINT uq_task_identity_link_attempt UNIQUE (task_identity, attempt_no),
    CONSTRAINT fk_task_identity_link_attempt
        FOREIGN KEY (task_identity, attempt_no)
        REFERENCES dispatch_attempt (task_identity, attempt_no)
        ON DELETE CASCADE,
    CONSTRAINT ck_task_identity_link_attempt_no CHECK (attempt_no >= 1)
);

CREATE INDEX IF NOT EXISTS ix_task_identity_link_correlation
    ON task_identity_link (correlation_id);
