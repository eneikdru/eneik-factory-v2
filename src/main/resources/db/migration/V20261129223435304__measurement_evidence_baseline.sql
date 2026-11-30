-- Measurement evidence baseline: pool dispatch attempts and Shadow A/B arm outcomes.
-- Every record carries the configuration version in force at dispatch time so that
-- scoring and calibration operate on evidence rather than impressions.

CREATE TABLE measurement_configuration (
    configuration_version VARCHAR(64) PRIMARY KEY,
    payload               TEXT        NOT NULL,
    activated_at          TIMESTAMPTZ NOT NULL,
    closed_at             TIMESTAMPTZ NULL,
    CONSTRAINT measurement_configuration_window_order
        CHECK (closed_at IS NULL OR closed_at > activated_at)
);

CREATE TABLE measurement_task_identity (
    task_identity_id UUID        PRIMARY KEY,
    task_input_ref   VARCHAR(255) NOT NULL,
    created_at       TIMESTAMPTZ  NOT NULL
);

CREATE TABLE measurement_dispatch_attempt (
    attempt_id            UUID         PRIMARY KEY,
    task_identity_id      UUID         NOT NULL,
    attempt_ordinal       INTEGER      NOT NULL,
    previous_attempt_id   UUID         NULL,
    worker_id             VARCHAR(128) NOT NULL,
    correlation_id        UUID         NOT NULL,
    ab_arm                VARCHAR(16)  NULL,
    configuration_version VARCHAR(64)  NOT NULL,
    outcome               VARCHAR(16)  NOT NULL,
    duration_millis       BIGINT       NOT NULL,
    started_at            TIMESTAMPTZ  NOT NULL,
    finished_at           TIMESTAMPTZ  NOT NULL,
    CONSTRAINT measurement_dispatch_attempt_task_fk
        FOREIGN KEY (task_identity_id) REFERENCES measurement_task_identity (task_identity_id),
    CONSTRAINT measurement_dispatch_attempt_previous_fk
        FOREIGN KEY (previous_attempt_id) REFERENCES measurement_dispatch_attempt (attempt_id),
    CONSTRAINT measurement_dispatch_attempt_configuration_fk
        FOREIGN KEY (configuration_version) REFERENCES measurement_configuration (configuration_version),
    CONSTRAINT measurement_dispatch_attempt_ordinal_positive
        CHECK (attempt_ordinal >= 1),
    CONSTRAINT measurement_dispatch_attempt_duration_non_negative
        CHECK (duration_millis >= 0),
    CONSTRAINT measurement_dispatch_attempt_time_order
        CHECK (finished_at >= started_at),
    CONSTRAINT measurement_dispatch_attempt_outcome_domain
        CHECK (outcome IN ('completed', 'failed')),
    CONSTRAINT measurement_dispatch_attempt_arm_domain
        CHECK (ab_arm IS NULL OR ab_arm IN ('control', 'treatment')),
    CONSTRAINT measurement_dispatch_attempt_requeue_chain
        CHECK ((attempt_ordinal = 1 AND previous_attempt_id IS NULL)
            OR (attempt_ordinal > 1 AND previous_attempt_id IS NOT NULL))
);

CREATE UNIQUE INDEX measurement_dispatch_attempt_identity_ordinal_uidx
    ON measurement_dispatch_attempt (task_identity_id, attempt_ordinal);

CREATE UNIQUE INDEX measurement_dispatch_attempt_previous_uidx
    ON measurement_dispatch_attempt (previous_attempt_id)
    WHERE previous_attempt_id IS NOT NULL;

CREATE INDEX measurement_dispatch_attempt_correlation_idx
    ON measurement_dispatch_attempt (correlation_id);

CREATE INDEX measurement_dispatch_attempt_configuration_idx
    ON measurement_dispatch_attempt (configuration_version, finished_at);

-- Shadow A/B runs: both arms must be stored under one correlation id and the
-- identical task input reference. The unique index makes a duplicated arm a
-- constraint violation instead of a silently double-counted observation.
CREATE UNIQUE INDEX measurement_dispatch_attempt_ab_arm_uidx
    ON measurement_dispatch_attempt (correlation_id, ab_arm)
    WHERE ab_arm IS NOT NULL;
