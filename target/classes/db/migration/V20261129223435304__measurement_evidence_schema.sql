-- Measurement evidence schema: pool dispatch and A/B outcome records.
-- Every record carries the configuration version in force so that scoring and
-- calibration operate on evidence rather than impressions.

CREATE TABLE measurement_configuration (
    configuration_version VARCHAR(64) PRIMARY KEY,
    window_started_at     TIMESTAMPTZ NOT NULL,
    window_closed_at      TIMESTAMPTZ,
    description           TEXT,
    CONSTRAINT measurement_configuration_window_order
        CHECK (window_closed_at IS NULL OR window_closed_at >= window_started_at)
);

CREATE TABLE measurement_task_identity (
    task_identity_id UUID PRIMARY KEY,
    task_input_ref   VARCHAR(255) NOT NULL,
    created_at       TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE TABLE measurement_dispatch_attempt (
    attempt_id            UUID PRIMARY KEY,
    task_identity_id      UUID NOT NULL
        REFERENCES measurement_task_identity (task_identity_id),
    attempt_ordinal       INTEGER NOT NULL,
    worker_id             VARCHAR(128) NOT NULL,
    duration_millis       BIGINT NOT NULL,
    outcome               VARCHAR(16) NOT NULL,
    configuration_version VARCHAR(64) NOT NULL
        REFERENCES measurement_configuration (configuration_version),
    correlation_id        UUID,
    ab_arm                VARCHAR(16),
    recorded_at           TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT measurement_dispatch_attempt_duration_non_negative
        CHECK (duration_millis >= 0),
    CONSTRAINT measurement_dispatch_attempt_ordinal_positive
        CHECK (attempt_ordinal >= 1),
    CONSTRAINT measurement_dispatch_attempt_outcome_known
        CHECK (outcome IN ('completed', 'failed')),
    CONSTRAINT measurement_dispatch_attempt_ab_arm_known
        CHECK (ab_arm IS NULL OR ab_arm IN ('control', 'treatment')),
    CONSTRAINT measurement_dispatch_attempt_ab_pairing
        CHECK ((correlation_id IS NULL) = (ab_arm IS NULL)),
    CONSTRAINT measurement_dispatch_attempt_unique_ordinal
        UNIQUE (task_identity_id, attempt_ordinal),
    CONSTRAINT measurement_dispatch_attempt_unique_ab_arm
        UNIQUE (correlation_id, ab_arm)
);

CREATE INDEX measurement_dispatch_attempt_configuration_idx
    ON measurement_dispatch_attempt (configuration_version, recorded_at);

CREATE INDEX measurement_dispatch_attempt_task_identity_idx
    ON measurement_dispatch_attempt (task_identity_id);

CREATE INDEX measurement_dispatch_attempt_correlation_idx
    ON measurement_dispatch_attempt (correlation_id)
    WHERE correlation_id IS NOT NULL;
