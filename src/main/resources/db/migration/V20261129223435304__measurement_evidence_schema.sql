-- Measurement evidence schema: pool dispatch attempts and Shadow A/B outcomes.
-- Stores worker id, duration, outcome and the configuration version in force,
-- so scoring and calibration operate on evidence rather than impressions.

CREATE TABLE measurement_config_window (
    config_version      VARCHAR(64)  NOT NULL,
    window_started_at   TIMESTAMPTZ  NOT NULL,
    window_closed_at    TIMESTAMPTZ,
    is_complete         BOOLEAN      NOT NULL DEFAULT FALSE,
    CONSTRAINT pk_measurement_config_window PRIMARY KEY (config_version),
    CONSTRAINT ck_measurement_config_window_order
        CHECK (window_closed_at IS NULL OR window_closed_at >= window_started_at),
    CONSTRAINT ck_measurement_config_window_complete
        CHECK (is_complete = FALSE OR window_closed_at IS NOT NULL)
);

CREATE TABLE measurement_task_identity (
    task_identity_id    UUID         NOT NULL,
    task_input_ref      VARCHAR(255) NOT NULL,
    created_at          TIMESTAMPTZ  NOT NULL DEFAULT now(),
    CONSTRAINT pk_measurement_task_identity PRIMARY KEY (task_identity_id),
    CONSTRAINT uq_measurement_task_identity_input_ref UNIQUE (task_input_ref)
);

CREATE TABLE measurement_dispatch_attempt (
    attempt_id          UUID         NOT NULL,
    task_identity_id    UUID         NOT NULL,
    correlation_id      UUID         NOT NULL,
    attempt_number      INTEGER      NOT NULL,
    worker_id           VARCHAR(128) NOT NULL,
    duration_ms         BIGINT       NOT NULL,
    outcome             VARCHAR(16)  NOT NULL,
    config_version      VARCHAR(64)  NOT NULL,
    ab_arm              VARCHAR(16),
    recorded_at         TIMESTAMPTZ  NOT NULL DEFAULT now(),
    CONSTRAINT pk_measurement_dispatch_attempt PRIMARY KEY (attempt_id),
    CONSTRAINT fk_measurement_dispatch_attempt_task
        FOREIGN KEY (task_identity_id)
        REFERENCES measurement_task_identity (task_identity_id),
    CONSTRAINT fk_measurement_dispatch_attempt_config
        FOREIGN KEY (config_version)
        REFERENCES measurement_config_window (config_version),
    CONSTRAINT uq_measurement_dispatch_attempt_ordinal
        UNIQUE (task_identity_id, attempt_number),
    CONSTRAINT ck_measurement_dispatch_attempt_duration
        CHECK (duration_ms >= 0),
    CONSTRAINT ck_measurement_dispatch_attempt_attempt_number
        CHECK (attempt_number >= 1),
    CONSTRAINT ck_measurement_dispatch_attempt_outcome
        CHECK (outcome IN ('completed', 'failed', 'requeued')),
    CONSTRAINT ck_measurement_dispatch_attempt_ab_arm
        CHECK (ab_arm IS NULL OR ab_arm IN ('control', 'treatment'))
);

CREATE INDEX ix_measurement_dispatch_attempt_task
    ON measurement_dispatch_attempt (task_identity_id, attempt_number);

CREATE INDEX ix_measurement_dispatch_attempt_correlation
    ON measurement_dispatch_attempt (correlation_id);

CREATE INDEX ix_measurement_dispatch_attempt_config
    ON measurement_dispatch_attempt (config_version, recorded_at);
