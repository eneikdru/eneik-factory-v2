-- Evidence baseline schema: pool dispatch and A/B outcome records.
-- Every dispatch and A/B outcome is stored with the configuration version in force,
-- so scoring and calibration operate on evidence rather than impressions.

CREATE TABLE configuration_window (
    id                  BIGSERIAL PRIMARY KEY,
    config_version      VARCHAR(64) NOT NULL,
    started_at          TIMESTAMPTZ NOT NULL,
    ended_at            TIMESTAMPTZ,
    is_complete         BOOLEAN NOT NULL DEFAULT FALSE,
    CONSTRAINT uq_configuration_window_version UNIQUE (config_version),
    CONSTRAINT ck_configuration_window_span CHECK (ended_at IS NULL OR ended_at >= started_at),
    CONSTRAINT ck_configuration_window_complete CHECK (NOT is_complete OR ended_at IS NOT NULL)
);

CREATE TABLE task_identity (
    id                  BIGSERIAL PRIMARY KEY,
    external_task_ref   VARCHAR(128) NOT NULL,
    created_at          TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT uq_task_identity_external_ref UNIQUE (external_task_ref)
);

CREATE TABLE dispatch_attempt (
    id                  BIGSERIAL PRIMARY KEY,
    task_identity_id    BIGINT NOT NULL REFERENCES task_identity (id),
    attempt_number      INTEGER NOT NULL,
    worker_id           VARCHAR(128) NOT NULL,
    duration_ms         BIGINT NOT NULL,
    outcome             VARCHAR(32) NOT NULL,
    config_version      VARCHAR(64) NOT NULL,
    correlation_id      VARCHAR(128),
    ab_arm              VARCHAR(16),
    task_input_ref      VARCHAR(256),
    recorded_at         TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT uq_dispatch_attempt_task_attempt UNIQUE (task_identity_id, attempt_number),
    CONSTRAINT ck_dispatch_attempt_duration CHECK (duration_ms >= 0),
    CONSTRAINT ck_dispatch_attempt_outcome CHECK (outcome IN ('completed', 'failed', 'requeued')),
    CONSTRAINT ck_dispatch_attempt_ab_arm CHECK (ab_arm IS NULL OR ab_arm IN ('A', 'B')),
    CONSTRAINT ck_dispatch_attempt_ab_pairing CHECK (
        (ab_arm IS NULL AND correlation_id IS NULL AND task_input_ref IS NULL)
        OR (ab_arm IS NOT NULL AND correlation_id IS NOT NULL AND task_input_ref IS NOT NULL)
    )
);

CREATE INDEX ix_dispatch_attempt_task_identity ON dispatch_attempt (task_identity_id);
CREATE INDEX ix_dispatch_attempt_config_version ON dispatch_attempt (config_version);
CREATE INDEX ix_dispatch_attempt_correlation ON dispatch_attempt (correlation_id);

-- A/B arms of one run share a correlation id and the identical task input reference.
CREATE UNIQUE INDEX uq_dispatch_attempt_ab_arm_per_correlation
    ON dispatch_attempt (correlation_id, ab_arm)
    WHERE correlation_id IS NOT NULL;

-- Calibration reads only evidence from complete configuration windows.
CREATE VIEW calibration_evidence AS
SELECT d.*
FROM dispatch_attempt d
JOIN configuration_window w ON w.config_version = d.config_version
WHERE w.is_complete = TRUE;
