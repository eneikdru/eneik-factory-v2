-- Measurement evidence baseline: pool dispatch attempts and Shadow A/B arm outcomes.
-- Version reserved by the orchestrator; do not renumber.

CREATE TABLE IF NOT EXISTS measurement_configuration_window (
    configuration_version VARCHAR(64) PRIMARY KEY,
    opened_at             TIMESTAMPTZ NOT NULL,
    closed_at             TIMESTAMPTZ,
    complete              BOOLEAN     NOT NULL DEFAULT FALSE,
    CONSTRAINT measurement_configuration_window_closed_after_open
        CHECK (closed_at IS NULL OR closed_at >= opened_at),
    CONSTRAINT measurement_configuration_window_complete_requires_close
        CHECK (NOT complete OR closed_at IS NOT NULL)
);

CREATE TABLE IF NOT EXISTS measurement_task_identity (
    task_identity_id UUID        PRIMARY KEY,
    external_task_ref VARCHAR(255) NOT NULL,
    created_at        TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT measurement_task_identity_external_ref_unique UNIQUE (external_task_ref)
);

CREATE TABLE IF NOT EXISTS measurement_dispatch_attempt (
    dispatch_attempt_id    UUID         PRIMARY KEY,
    task_identity_id       UUID         NOT NULL,
    attempt_ordinal        INTEGER      NOT NULL,
    worker_id              VARCHAR(128) NOT NULL,
    duration_millis        BIGINT       NOT NULL,
    outcome                VARCHAR(32)  NOT NULL,
    configuration_version  VARCHAR(64)  NOT NULL,
    correlation_id         UUID         NOT NULL,
    task_input_ref         VARCHAR(512) NOT NULL,
    recorded_at            TIMESTAMPTZ  NOT NULL DEFAULT now(),
    CONSTRAINT measurement_dispatch_attempt_task_fk
        FOREIGN KEY (task_identity_id) REFERENCES measurement_task_identity (task_identity_id),
    CONSTRAINT measurement_dispatch_attempt_config_fk
        FOREIGN KEY (configuration_version) REFERENCES measurement_configuration_window (configuration_version),
    CONSTRAINT measurement_dispatch_attempt_duration_non_negative CHECK (duration_millis >= 0),
    CONSTRAINT measurement_dispatch_attempt_ordinal_positive CHECK (attempt_ordinal >= 1),
    CONSTRAINT measurement_dispatch_attempt_outcome_known
        CHECK (outcome IN ('COMPLETED', 'FAILED', 'REQUEUED', 'CANCELLED')),
    CONSTRAINT measurement_dispatch_attempt_identity_ordinal_unique
        UNIQUE (task_identity_id, attempt_ordinal)
);

CREATE INDEX IF NOT EXISTS measurement_dispatch_attempt_config_idx
    ON measurement_dispatch_attempt (configuration_version, recorded_at);

CREATE INDEX IF NOT EXISTS measurement_dispatch_attempt_correlation_idx
    ON measurement_dispatch_attempt (correlation_id);

CREATE TABLE IF NOT EXISTS measurement_ab_arm_outcome (
    ab_arm_outcome_id      UUID         PRIMARY KEY,
    correlation_id         UUID         NOT NULL,
    arm                    VARCHAR(16)  NOT NULL,
    task_input_ref         VARCHAR(512) NOT NULL,
    dispatch_attempt_id    UUID         NOT NULL,
    configuration_version  VARCHAR(64)  NOT NULL,
    outcome                VARCHAR(32)  NOT NULL,
    score                  NUMERIC(12, 6),
    recorded_at            TIMESTAMPTZ  NOT NULL DEFAULT now(),
    CONSTRAINT measurement_ab_arm_outcome_attempt_fk
        FOREIGN KEY (dispatch_attempt_id) REFERENCES measurement_dispatch_attempt (dispatch_attempt_id),
    CONSTRAINT measurement_ab_arm_outcome_config_fk
        FOREIGN KEY (configuration_version) REFERENCES measurement_configuration_window (configuration_version),
    CONSTRAINT measurement_ab_arm_outcome_arm_known CHECK (arm IN ('CONTROL', 'TREATMENT')),
    CONSTRAINT measurement_ab_arm_outcome_outcome_known
        CHECK (outcome IN ('COMPLETED', 'FAILED', 'REQUEUED', 'CANCELLED')),
    CONSTRAINT measurement_ab_arm_outcome_correlation_arm_unique
        UNIQUE (correlation_id, arm)
);

CREATE INDEX IF NOT EXISTS measurement_ab_arm_outcome_correlation_idx
    ON measurement_ab_arm_outcome (correlation_id);

CREATE INDEX IF NOT EXISTS measurement_ab_arm_outcome_config_idx
    ON measurement_ab_arm_outcome (configuration_version, recorded_at);
