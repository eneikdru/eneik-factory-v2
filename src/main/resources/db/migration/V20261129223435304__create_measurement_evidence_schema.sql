-- Measurement evidence baseline: pool dispatch attempts and A/B arm outcomes.
-- Every record carries the configuration version in force at dispatch time so
-- scoring and calibration operate on evidence rather than impressions.

CREATE TABLE dispatch_attempt (
    attempt_id            BIGSERIAL    PRIMARY KEY,
    correlation_id        UUID         NOT NULL,
    task_identity         VARCHAR(128) NOT NULL,
    worker_id             VARCHAR(128) NOT NULL,
    configuration_version VARCHAR(64)  NOT NULL,
    task_input_ref        VARCHAR(512) NOT NULL,
    outcome               VARCHAR(32)  NOT NULL,
    duration_millis       BIGINT       NOT NULL,
    attempt_number        INTEGER      NOT NULL,
    started_at            TIMESTAMPTZ  NOT NULL,
    finished_at           TIMESTAMPTZ  NOT NULL,
    CONSTRAINT dispatch_attempt_outcome_chk
        CHECK (outcome IN ('SUCCEEDED', 'FAILED', 'CANCELLED', 'TIMED_OUT')),
    CONSTRAINT dispatch_attempt_duration_chk
        CHECK (duration_millis >= 0),
    CONSTRAINT dispatch_attempt_number_chk
        CHECK (attempt_number >= 1),
    CONSTRAINT dispatch_attempt_finished_after_started_chk
        CHECK (finished_at >= started_at)
);

CREATE INDEX dispatch_attempt_correlation_idx
    ON dispatch_attempt (correlation_id);

CREATE INDEX dispatch_attempt_task_identity_idx
    ON dispatch_attempt (task_identity, attempt_number);

CREATE INDEX dispatch_attempt_config_window_idx
    ON dispatch_attempt (configuration_version, finished_at);

-- One row per A/B arm. Both arms of a run share the same correlation_id and
-- must reference the identical task input.
CREATE TABLE ab_arm_outcome (
    arm_outcome_id        BIGSERIAL    PRIMARY KEY,
    correlation_id        UUID         NOT NULL,
    arm                   VARCHAR(8)   NOT NULL,
    task_input_ref        VARCHAR(512) NOT NULL,
    configuration_version VARCHAR(64)  NOT NULL,
    worker_id             VARCHAR(128) NOT NULL,
    outcome               VARCHAR(32)  NOT NULL,
    duration_millis       BIGINT       NOT NULL,
    recorded_at           TIMESTAMPTZ  NOT NULL,
    CONSTRAINT ab_arm_outcome_arm_chk
        CHECK (arm IN ('A', 'B')),
    CONSTRAINT ab_arm_outcome_outcome_chk
        CHECK (outcome IN ('SUCCEEDED', 'FAILED', 'CANCELLED', 'TIMED_OUT')),
    CONSTRAINT ab_arm_outcome_duration_chk
        CHECK (duration_millis >= 0),
    CONSTRAINT ab_arm_outcome_unique_arm
        UNIQUE (correlation_id, arm)
);

CREATE INDEX ab_arm_outcome_correlation_idx
    ON ab_arm_outcome (correlation_id);

CREATE INDEX ab_arm_outcome_config_window_idx
    ON ab_arm_outcome (configuration_version, recorded_at);

-- Links every attempt of a requeued task to a single task identity so that a
-- task completed on a second worker after a first-worker failure remains one
-- logical unit of work.
CREATE TABLE task_identity_link (
    link_id        BIGSERIAL    PRIMARY KEY,
    task_identity  VARCHAR(128) NOT NULL,
    attempt_id     BIGINT       NOT NULL,
    linked_at      TIMESTAMPTZ  NOT NULL,
    CONSTRAINT task_identity_link_attempt_fk
        FOREIGN KEY (attempt_id) REFERENCES dispatch_attempt (attempt_id)
        ON DELETE CASCADE,
    CONSTRAINT task_identity_link_unique_attempt
        UNIQUE (attempt_id)
);

CREATE INDEX task_identity_link_identity_idx
    ON task_identity_link (task_identity);

-- A configuration window is complete when it has at least one dispatch attempt
-- and every attempt in it has a terminal outcome recorded. Calibration queries
-- must read only from this view.
CREATE VIEW complete_configuration_window AS
SELECT
    configuration_version,
    MIN(started_at)  AS window_started_at,
    MAX(finished_at) AS window_finished_at,
    COUNT(*)         AS attempt_count
FROM dispatch_attempt
GROUP BY configuration_version
HAVING COUNT(*) > 0
   AND COUNT(*) = COUNT(outcome);
