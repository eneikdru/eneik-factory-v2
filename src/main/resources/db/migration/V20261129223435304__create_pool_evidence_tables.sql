-- Consolidated measurement and pool evidence schema.
-- Stores pool dispatch telemetry, dispatch attempts, and Shadow A/B run outcomes
-- together with configuration windows so scoring and calibration operate on evidence.

CREATE TABLE pool_dispatch (
    id                  BIGSERIAL    PRIMARY KEY,
    task_identity       VARCHAR(128) NOT NULL,
    correlation_id      VARCHAR(128) NOT NULL,
    worker_id           VARCHAR(128) NOT NULL,
    config_version      VARCHAR(64)  NOT NULL,
    outcome             VARCHAR(32)  NOT NULL,
    duration_ms         BIGINT       NOT NULL,
    created_at          TIMESTAMPTZ  NOT NULL DEFAULT now(),
    CONSTRAINT ck_pool_dispatch_duration CHECK (duration_ms >= 0)
);

CREATE TABLE pool_dispatch_attempt (
    id                  BIGSERIAL    PRIMARY KEY,
    pool_dispatch_id    BIGINT       REFERENCES pool_dispatch (id) ON DELETE CASCADE,
    task_identity       VARCHAR(128) NOT NULL,
    attempt_no          INTEGER      NOT NULL,
    correlation_id      VARCHAR(128) NOT NULL,
    worker_id           VARCHAR(128) NOT NULL,
    config_version      VARCHAR(64)  NOT NULL,
    outcome             VARCHAR(32)  NOT NULL,
    duration_ms         BIGINT       NOT NULL,
    created_at          TIMESTAMPTZ  NOT NULL DEFAULT now(),
    CONSTRAINT uq_pool_dispatch_attempt_task_no UNIQUE (task_identity, attempt_no),
    CONSTRAINT ck_pool_dispatch_attempt_no CHECK (attempt_no >= 1),
    CONSTRAINT ck_pool_dispatch_attempt_duration CHECK (duration_ms >= 0)
);

CREATE INDEX ix_pool_dispatch_attempt_task_identity
    ON pool_dispatch_attempt (task_identity);

CREATE TABLE ab_run (
    id                    BIGSERIAL    PRIMARY KEY,
    correlation_id        VARCHAR(128) NOT NULL,
    task_identity         VARCHAR(128),
    task_input_ref        VARCHAR(256) NOT NULL,
    arm                   VARCHAR(16),
    worker_id             VARCHAR(128),
    outcome               VARCHAR(32),
    duration_ms           BIGINT,
    config_version        VARCHAR(64),
    configuration_version VARCHAR(128),
    window_started_at     TIMESTAMPTZ,
    window_closed_at      TIMESTAMPTZ,
    started_at            TIMESTAMPTZ,
    finished_at           TIMESTAMPTZ,
    CONSTRAINT ab_run_arm_chk
        CHECK (arm IS NULL OR arm IN ('A', 'B', 'CONTROL', 'TREATMENT')),
    CONSTRAINT ab_run_outcome_chk
        CHECK (outcome IS NULL OR outcome IN ('COMPLETED', 'FAILED')),
    CONSTRAINT ab_run_duration_chk
        CHECK (duration_ms IS NULL OR duration_ms >= 0),
    CONSTRAINT ab_run_correlation_arm_uq
        UNIQUE (correlation_id, arm)
);

CREATE INDEX ix_ab_run_config_version
    ON ab_run (config_version, window_started_at, window_closed_at);

CREATE INDEX ab_run_correlation_idx
    ON ab_run (correlation_id);

CREATE INDEX ab_run_config_window_idx
    ON ab_run (configuration_version, finished_at);

CREATE TABLE ab_run_arm_outcome (
    id                  BIGSERIAL    PRIMARY KEY,
    ab_run_id           BIGINT       NOT NULL REFERENCES ab_run (id) ON DELETE CASCADE,
    arm                 VARCHAR(16)  NOT NULL,
    worker_id           VARCHAR(128) NOT NULL,
    outcome             VARCHAR(32)  NOT NULL,
    duration_ms         BIGINT       NOT NULL,
    recorded_at         TIMESTAMPTZ  NOT NULL DEFAULT now(),
    CONSTRAINT uq_ab_run_arm_outcome_run_arm UNIQUE (ab_run_id, arm),
    CONSTRAINT ck_ab_run_arm_outcome_duration CHECK (duration_ms >= 0)
);

CREATE TABLE pool_dispatch_evidence (
    id                    BIGSERIAL    PRIMARY KEY,
    task_identity         VARCHAR(128) NOT NULL,
    correlation_id        VARCHAR(128) NOT NULL,
    worker_id             VARCHAR(128) NOT NULL,
    duration_ms           BIGINT       NOT NULL,
    outcome               VARCHAR(32)  NOT NULL,
    configuration_version VARCHAR(128) NOT NULL,
    recorded_at           TIMESTAMPTZ  NOT NULL DEFAULT now(),
    CONSTRAINT ck_pool_dispatch_evidence_duration CHECK (duration_ms >= 0)
);

CREATE INDEX ix_pool_dispatch_config_window
    ON pool_dispatch_evidence (configuration_version, recorded_at);

CREATE TABLE ab_run_outcome (
    id                    BIGSERIAL    PRIMARY KEY,
    correlation_id        VARCHAR(128) NOT NULL,
    task_input_ref        VARCHAR(256) NOT NULL,
    arm                   VARCHAR(16)  NOT NULL,
    worker_id             VARCHAR(128) NOT NULL,
    outcome               VARCHAR(32)  NOT NULL,
    duration_ms           BIGINT       NOT NULL,
    configuration_version VARCHAR(128) NOT NULL,
    recorded_at           TIMESTAMPTZ  NOT NULL DEFAULT now(),
    CONSTRAINT uq_ab_run_outcome_correlation_arm UNIQUE (correlation_id, arm),
    CONSTRAINT ck_ab_run_outcome_duration CHECK (duration_ms >= 0)
);

CREATE INDEX ix_ab_run_config_window
    ON ab_run_outcome (configuration_version, recorded_at);

CREATE TABLE dispatch_attempt (
    id                    BIGSERIAL    PRIMARY KEY,
    task_identity         VARCHAR(128) NOT NULL,
    attempt_no            INTEGER,
    attempt_number        INTEGER,
    worker_id             VARCHAR(128) NOT NULL,
    outcome               VARCHAR(32)  NOT NULL,
    duration_ms           BIGINT       NOT NULL,
    configuration_version VARCHAR(128) NOT NULL,
    correlation_id        VARCHAR(128),
    task_input_ref        VARCHAR(256),
    started_at            TIMESTAMPTZ  NOT NULL,
    finished_at           TIMESTAMPTZ  NOT NULL,
    CONSTRAINT dispatch_attempt_outcome_chk
        CHECK (outcome IN ('COMPLETED', 'FAILED', 'REQUEUED')),
    CONSTRAINT dispatch_attempt_duration_chk
        CHECK (duration_ms >= 0),
    CONSTRAINT dispatch_attempt_identity_attempt_uq
        UNIQUE (task_identity, attempt_no)
);

CREATE INDEX dispatch_attempt_task_identity_idx
    ON dispatch_attempt (task_identity);

CREATE INDEX dispatch_attempt_config_window_idx
    ON dispatch_attempt (configuration_version, finished_at);

CREATE INDEX dispatch_attempt_correlation_idx
    ON dispatch_attempt (correlation_id);

CREATE TABLE evidence_config_window (
    config_version    VARCHAR(64)  NOT NULL,
    window_started_at TIMESTAMPTZ  NOT NULL,
    window_closed_at  TIMESTAMPTZ,
    is_complete       BOOLEAN      NOT NULL DEFAULT FALSE,
    created_at        TIMESTAMPTZ  NOT NULL DEFAULT now(),
    CONSTRAINT pk_evidence_config_window PRIMARY KEY (config_version),
    CONSTRAINT ck_evidence_config_window_closed CHECK (
        (is_complete = FALSE AND window_closed_at IS NULL)
        OR (is_complete = TRUE AND window_closed_at IS NOT NULL
            AND window_closed_at >= window_started_at)
    )
);

CREATE TABLE evidence_task_identity (
    task_identity_id  UUID         NOT NULL,
    task_input_ref    VARCHAR(255) NOT NULL,
    created_at        TIMESTAMPTZ  NOT NULL DEFAULT now(),
    CONSTRAINT pk_evidence_task_identity PRIMARY KEY (task_identity_id),
    CONSTRAINT uq_evidence_task_identity_input_ref UNIQUE (task_input_ref)
);

CREATE TABLE evidence_dispatch_attempt (
    attempt_id        UUID         NOT NULL,
    task_identity_id  UUID         NOT NULL,
    attempt_ordinal   INTEGER      NOT NULL,
    worker_id         VARCHAR(128) NOT NULL,
    duration_ms       BIGINT       NOT NULL,
    outcome           VARCHAR(32)  NOT NULL,
    config_version    VARCHAR(64)  NOT NULL,
    correlation_id    UUID         NOT NULL,
    task_input_ref    VARCHAR(255) NOT NULL,
    ab_arm            VARCHAR(16),
    recorded_at       TIMESTAMPTZ  NOT NULL DEFAULT now(),
    CONSTRAINT pk_evidence_dispatch_attempt PRIMARY KEY (attempt_id),
    CONSTRAINT fk_evidence_dispatch_attempt_task
        FOREIGN KEY (task_identity_id)
        REFERENCES evidence_task_identity (task_identity_id),
    CONSTRAINT fk_evidence_dispatch_attempt_config
        FOREIGN KEY (config_version)
        REFERENCES evidence_config_window (config_version),
    CONSTRAINT uq_evidence_dispatch_attempt_ordinal
        UNIQUE (task_identity_id, attempt_ordinal),
    CONSTRAINT ck_evidence_dispatch_attempt_duration CHECK (duration_ms >= 0),
    CONSTRAINT ck_evidence_dispatch_attempt_ordinal CHECK (attempt_ordinal >= 1),
    CONSTRAINT ck_evidence_dispatch_attempt_outcome CHECK (
        outcome IN ('completed', 'failed', 'cancelled')
    ),
    CONSTRAINT ck_evidence_dispatch_attempt_ab_arm CHECK (
        ab_arm IS NULL OR ab_arm IN ('control', 'treatment')
    )
);

CREATE INDEX ix_evidence_dispatch_attempt_correlation
    ON evidence_dispatch_attempt (correlation_id);

CREATE INDEX ix_evidence_dispatch_attempt_config_recorded
    ON evidence_dispatch_attempt (config_version, recorded_at);

CREATE INDEX ix_evidence_dispatch_attempt_task
    ON evidence_dispatch_attempt (task_identity_id);

CREATE TABLE measurement_configuration_window (
    id                    BIGSERIAL PRIMARY KEY,
    configuration_version VARCHAR(64) NOT NULL,
    opened_at             TIMESTAMPTZ NOT NULL,
    closed_at             TIMESTAMPTZ NULL,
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

CREATE TABLE evidence_configuration_window (
    id                    BIGSERIAL PRIMARY KEY,
    configuration_version VARCHAR(64) NOT NULL,
    opened_at             TIMESTAMPTZ NOT NULL,
    closed_at             TIMESTAMPTZ,
    CONSTRAINT uq_evidence_configuration_version UNIQUE (configuration_version)
);

CREATE TABLE evidence_ab_run (
    id                    BIGSERIAL PRIMARY KEY,
    correlation_id        VARCHAR(128) NOT NULL,
    task_input_ref        VARCHAR(256) NOT NULL,
    configuration_version VARCHAR(64) NOT NULL,
    created_at            TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT uq_evidence_ab_run_correlation UNIQUE (correlation_id)
);

CREATE TABLE evidence_ab_arm_outcome (
    id                    BIGSERIAL PRIMARY KEY,
    ab_run_id             BIGINT NOT NULL REFERENCES evidence_ab_run (id) ON DELETE CASCADE,
    arm                   VARCHAR(16) NOT NULL,
    worker_id             VARCHAR(128) NOT NULL,
    outcome               VARCHAR(32) NOT NULL,
    duration_ms           BIGINT NOT NULL,
    recorded_at           TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT uq_evidence_ab_arm_outcome UNIQUE (ab_run_id, arm)
);

CREATE TABLE configuration_window (
    id                    BIGSERIAL PRIMARY KEY,
    configuration_version VARCHAR(64) NOT NULL,
    opened_at             TIMESTAMPTZ NOT NULL,
    closed_at             TIMESTAMPTZ,
    CONSTRAINT uq_configuration_window_version UNIQUE (configuration_version)
);

CREATE TABLE dispatch_task (
    id                    BIGSERIAL PRIMARY KEY,
    task_identity         VARCHAR(128) NOT NULL,
    task_input_ref        VARCHAR(256) NOT NULL,
    created_at            TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT uq_dispatch_task_identity UNIQUE (task_identity)
);

CREATE TABLE ab_arm_outcome (
    id                    BIGSERIAL PRIMARY KEY,
    correlation_id        VARCHAR(128) NOT NULL,
    arm                   VARCHAR(16) NOT NULL,
    worker_id             VARCHAR(128) NOT NULL,
    outcome               VARCHAR(32) NOT NULL,
    duration_ms           BIGINT NOT NULL,
    configuration_version VARCHAR(64) NOT NULL,
    recorded_at           TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT uq_ab_arm_outcome_correlation_arm UNIQUE (correlation_id, arm)
);
