-- Measurement evidence schema: pool dispatch attempts and Shadow A/B outcomes.
-- BARCAN-TAG-08: evidence baseline for scoring and weight calibration.
-- Additive-only migration; no destructive statements.
--
-- Normalized to 3NF: configuration identity, task identity and attempt evidence
-- are separate relations, so a requeued task links all its attempts to one task
-- identity and calibration can restrict itself to complete configuration windows.

-- Immutable record of a configuration version in force. A window is only usable
-- as calibration evidence once closed_at is set (i.e. the window is complete).
CREATE TABLE IF NOT EXISTS measurement_configuration_window (
    id                    BIGSERIAL    PRIMARY KEY,
    configuration_version VARCHAR(64)  NOT NULL,
    opened_at             TIMESTAMPTZ  NOT NULL,
    closed_at             TIMESTAMPTZ  NULL,
    CONSTRAINT uq_measurement_configuration_version
        UNIQUE (configuration_version),
    CONSTRAINT ck_measurement_configuration_window_order
        CHECK (closed_at IS NULL OR closed_at >= opened_at)
);

-- Stable identity for a unit of dispatched work. A requeue after worker failure
-- reuses the same task_identity, so every attempt is linked to one task.
CREATE TABLE IF NOT EXISTS measurement_task_identity (
    id            BIGSERIAL    PRIMARY KEY,
    task_identity VARCHAR(128) NOT NULL,
    task_input_ref VARCHAR(256) NOT NULL,
    created_at    TIMESTAMPTZ  NOT NULL DEFAULT now(),
    CONSTRAINT uq_measurement_task_identity UNIQUE (task_identity)
);

-- One row per worker attempt at a task. Stores worker id, duration, outcome and
-- the configuration version in force at dispatch time.
CREATE TABLE IF NOT EXISTS measurement_dispatch_attempt (
    id                      BIGSERIAL    PRIMARY KEY,
    task_identity_id        BIGINT       NOT NULL
        REFERENCES measurement_task_identity (id),
    configuration_window_id BIGINT       NOT NULL
        REFERENCES measurement_configuration_window (id),
    worker_id               VARCHAR(128) NOT NULL,
    attempt_number          INTEGER      NOT NULL,
    correlation_id          VARCHAR(128) NOT NULL,
    ab_arm                  VARCHAR(16)  NULL,
    outcome                 VARCHAR(16)  NOT NULL DEFAULT 'PENDING',
    duration_millis         BIGINT       NULL,
    started_at              TIMESTAMPTZ  NOT NULL DEFAULT now(),
    finished_at             TIMESTAMPTZ  NULL,
    CONSTRAINT uq_measurement_dispatch_attempt
        UNIQUE (task_identity_id, attempt_number),
    CONSTRAINT ck_measurement_dispatch_attempt_number
        CHECK (attempt_number >= 1),
    CONSTRAINT ck_measurement_dispatch_attempt_outcome
        CHECK (outcome IN ('PENDING', 'SUCCEEDED', 'FAILED', 'CANCELLED')),
    CONSTRAINT ck_measurement_dispatch_attempt_arm
        CHECK (ab_arm IS NULL OR ab_arm IN ('A', 'B')),
    CONSTRAINT ck_measurement_dispatch_attempt_duration
        CHECK (duration_millis IS NULL OR duration_millis >= 0),
    CONSTRAINT ck_measurement_dispatch_attempt_finish_order
        CHECK (finished_at IS NULL OR finished_at >= started_at)
);

CREATE INDEX IF NOT EXISTS ix_measurement_dispatch_attempt_correlation
    ON measurement_dispatch_attempt (correlation_id);

CREATE INDEX IF NOT EXISTS ix_measurement_dispatch_attempt_task
    ON measurement_dispatch_attempt (task_identity_id);

CREATE INDEX IF NOT EXISTS ix_measurement_dispatch_attempt_window
    ON measurement_dispatch_attempt (configuration_window_id);

-- Shadow A/B run: both arms of one run share the correlation id and the
-- identical task input reference, which is what makes the outcomes comparable.
CREATE TABLE IF NOT EXISTS measurement_ab_run (
    id                      BIGSERIAL    PRIMARY KEY,
    correlation_id          VARCHAR(128) NOT NULL,
    task_input_ref          VARCHAR(256) NOT NULL,
    configuration_window_id BIGINT       NOT NULL
        REFERENCES measurement_configuration_window (id),
    opened_at               TIMESTAMPTZ  NOT NULL DEFAULT now(),
    closed_at               TIMESTAMPTZ  NULL,
    CONSTRAINT uq_measurement_ab_run_correlation UNIQUE (correlation_id),
    CONSTRAINT ck_measurement_ab_run_window_order
        CHECK (closed_at IS NULL OR closed_at >= opened_at)
);

CREATE INDEX IF NOT EXISTS ix_measurement_ab_run_task_input_ref
    ON measurement_ab_run (task_input_ref);

CREATE INDEX IF NOT EXISTS ix_measurement_ab_run_window
    ON measurement_ab_run (configuration_window_id);

-- One row per arm outcome. The arm's evidence is the dispatch attempt it points
-- at, so worker id, duration and outcome are never duplicated across relations.
CREATE TABLE IF NOT EXISTS measurement_ab_arm_outcome (
    id             BIGSERIAL    PRIMARY KEY,
    ab_run_id      BIGINT       NOT NULL
        REFERENCES measurement_ab_run (id) ON DELETE CASCADE,
    arm            VARCHAR(16)  NOT NULL,
    attempt_id     BIGINT       NOT NULL
        REFERENCES measurement_dispatch_attempt (id),
    outcome        VARCHAR(16)  NOT NULL,
    recorded_at    TIMESTAMPTZ  NOT NULL DEFAULT now(),
    CONSTRAINT uq_measurement_ab_arm_outcome UNIQUE (ab_run_id, arm),
    CONSTRAINT ck_measurement_ab_arm_outcome_arm
        CHECK (arm IN ('A', 'B')),
    CONSTRAINT ck_measurement_ab_arm_outcome_outcome
        CHECK (outcome IN ('SUCCEEDED', 'FAILED', 'CANCELLED'))
);

CREATE INDEX IF NOT EXISTS ix_measurement_ab_arm_outcome_attempt
    ON measurement_ab_arm_outcome (attempt_id);
