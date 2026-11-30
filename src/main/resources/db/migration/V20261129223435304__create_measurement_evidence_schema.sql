-- Measurement evidence schema: pool dispatch attempts and Shadow A/B outcomes.
-- Normalized to 3NF: configuration identity, task identity and attempt evidence are separate relations.

CREATE TABLE measurement_configuration_window (
    id                  BIGSERIAL PRIMARY KEY,
    configuration_version VARCHAR(64) NOT NULL,
    opened_at           TIMESTAMPTZ NOT NULL,
    closed_at           TIMESTAMPTZ NULL,
    CONSTRAINT uq_measurement_configuration_version UNIQUE (configuration_version),
    CONSTRAINT ck_measurement_configuration_window_order CHECK (closed_at IS NULL OR closed_at >= opened_at)
);

CREATE TABLE measurement_task_identity (
    id                  BIGSERIAL PRIMARY KEY,
    task_identity       VARCHAR(128) NOT NULL,
    task_input_ref      VARCHAR(256) NOT NULL,
    created_at          TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT uq_measurement_task_identity UNIQUE (task_identity)
);

CREATE TABLE measurement_dispatch_attempt (
    id                      BIGSERIAL PRIMARY KEY,
    task_identity_id        BIGINT NOT NULL REFERENCES measurement_task_identity (id),
    configuration_window_id BIGINT NOT NULL REFERENCES measurement_configuration_window (id),
    worker_id               VARCHAR(128) NOT NULL,
    attempt_number          INTEGER NOT NULL,
    correlation_id          VARCHAR(128) NOT NULL,
    ab_arm                  VARCHAR(16) NULL,
    outcome                 VARCHAR(16) NOT NULL DEFAULT 'PENDING',
    duration_millis         BIGINT NULL,
    started_at              TIMESTAMPTZ NOT NULL DEFAULT now(),
    finished_at             TIMESTAMPTZ NULL,
    CONSTRAINT uq_measurement_dispatch_attempt UNIQUE (task_identity_id, attempt_number),
    CONSTRAINT ck_measurement_dispatch_attempt_number CHECK (attempt_number >= 1),
    CONSTRAINT ck_measurement_dispatch_attempt_outcome CHECK (outcome IN ('PENDING', 'SUCCEEDED', 'FAILED', 'CANCELLED')),
    CONSTRAINT ck_measurement_dispatch_attempt_arm CHECK (ab_arm IS NULL OR ab_arm IN ('A', 'B')),
    CONSTRAINT ck_measurement_dispatch_attempt_duration CHECK (duration_millis IS NULL OR duration_millis >= 0),
    CONSTRAINT ck_measurement_dispatch_attempt_finish_order CHECK (finished_at IS NULL OR finished_at >= started_at)
);

CREATE INDEX ix_measurement_dispatch_attempt_correlation ON measurement_dispatch_attempt (correlation_id);
CREATE INDEX ix_measurement_dispatch_attempt_task ON measurement_dispatch_attempt (task_identity_id);
CREATE INDEX ix_measurement_dispatch_attempt_window ON measurement_dispatch_attempt (configuration_window_id);

-- Shadow A/B arm outcomes. Both arms of one run share the correlation id; the
-- task input reference is reached through the shared task identity, so the two
-- arms are provably comparable on identical input.
CREATE TABLE measurement_ab_arm_outcome (
    id                  BIGSERIAL PRIMARY KEY,
    correlation_id      VARCHAR(128) NOT NULL,
    ab_arm              VARCHAR(16) NOT NULL,
    dispatch_attempt_id BIGINT NOT NULL REFERENCES measurement_dispatch_attempt (id),
    outcome             VARCHAR(16) NOT NULL,
    recorded_at         TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT uq_measurement_ab_arm_outcome UNIQUE (correlation_id, ab_arm),
    CONSTRAINT ck_measurement_ab_arm_outcome_arm CHECK (ab_arm IN ('A', 'B')),
    CONSTRAINT ck_measurement_ab_arm_outcome_outcome CHECK (outcome IN ('SUCCEEDED', 'FAILED', 'CANCELLED'))
);

CREATE INDEX ix_measurement_ab_arm_outcome_correlation ON measurement_ab_arm_outcome (correlation_id);
CREATE INDEX ix_measurement_ab_arm_outcome_attempt ON measurement_ab_arm_outcome (dispatch_attempt_id);
