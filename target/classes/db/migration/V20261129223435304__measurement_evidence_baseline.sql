-- Measurement evidence baseline: pool dispatch telemetry and Shadow A/B outcomes.
-- Every record carries the configuration version in force so that scoring and
-- calibration operate on evidence rather than impressions.

CREATE TABLE measurement_config_window (
    config_version      VARCHAR(64)  NOT NULL,
    window_started_at   TIMESTAMPTZ  NOT NULL,
    window_closed_at    TIMESTAMPTZ,
    description         TEXT,
    CONSTRAINT pk_measurement_config_window PRIMARY KEY (config_version),
    CONSTRAINT ck_measurement_config_window_order
        CHECK (window_closed_at IS NULL OR window_closed_at >= window_started_at)
);

CREATE TABLE measurement_task_identity (
    task_identity       UUID         NOT NULL,
    task_input_ref      VARCHAR(255) NOT NULL,
    created_at          TIMESTAMPTZ  NOT NULL DEFAULT now(),
    CONSTRAINT pk_measurement_task_identity PRIMARY KEY (task_identity)
);

CREATE TABLE measurement_dispatch_attempt (
    attempt_id          UUID         NOT NULL,
    task_identity       UUID         NOT NULL,
    correlation_id      UUID         NOT NULL,
    config_version      VARCHAR(64)  NOT NULL,
    worker_id           VARCHAR(128) NOT NULL,
    attempt_ordinal     INTEGER      NOT NULL,
    ab_arm              VARCHAR(16),
    started_at          TIMESTAMPTZ  NOT NULL,
    finished_at         TIMESTAMPTZ,
    duration_ms         BIGINT,
    outcome             VARCHAR(16),
    CONSTRAINT pk_measurement_dispatch_attempt PRIMARY KEY (attempt_id),
    CONSTRAINT fk_measurement_dispatch_attempt_task
        FOREIGN KEY (task_identity) REFERENCES measurement_task_identity (task_identity),
    CONSTRAINT fk_measurement_dispatch_attempt_config
        FOREIGN KEY (config_version) REFERENCES measurement_config_window (config_version),
    CONSTRAINT ck_measurement_dispatch_attempt_ordinal CHECK (attempt_ordinal >= 1),
    CONSTRAINT ck_measurement_dispatch_attempt_arm
        CHECK (ab_arm IS NULL OR ab_arm IN ('A', 'B')),
    CONSTRAINT ck_measurement_dispatch_attempt_outcome
        CHECK (outcome IS NULL OR outcome IN ('completed', 'failed')),
    CONSTRAINT ck_measurement_dispatch_attempt_duration
        CHECK (duration_ms IS NULL OR duration_ms >= 0),
    CONSTRAINT ck_measurement_dispatch_attempt_finish
        CHECK ((outcome IS NULL AND finished_at IS NULL AND duration_ms IS NULL)
            OR (outcome IS NOT NULL AND finished_at IS NOT NULL AND duration_ms IS NOT NULL)),
    CONSTRAINT uq_measurement_dispatch_attempt_ordinal
        UNIQUE (task_identity, attempt_ordinal)
);

CREATE INDEX ix_measurement_dispatch_attempt_task
    ON measurement_dispatch_attempt (task_identity);

CREATE INDEX ix_measurement_dispatch_attempt_correlation
    ON measurement_dispatch_attempt (correlation_id);

CREATE INDEX ix_measurement_dispatch_attempt_config_finished
    ON measurement_dispatch_attempt (config_version, finished_at);
