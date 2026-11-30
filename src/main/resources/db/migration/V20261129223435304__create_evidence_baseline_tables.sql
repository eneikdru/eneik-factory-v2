-- Evidence baseline: pool dispatch and A/B run telemetry.
-- Stores every dispatch attempt and A/B outcome together with the configuration
-- version in force, so scoring and calibration operate on evidence.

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

CREATE TABLE evidence_ab_arm_outcome (
    ab_outcome_id     UUID         NOT NULL,
    correlation_id    UUID         NOT NULL,
    task_identity_id  UUID         NOT NULL,
    task_input_ref    VARCHAR(255) NOT NULL,
    ab_arm            VARCHAR(16)  NOT NULL,
    worker_id         VARCHAR(128) NOT NULL,
    duration_ms       BIGINT       NOT NULL,
    outcome           VARCHAR(32)  NOT NULL,
    config_version    VARCHAR(64)  NOT NULL,
    recorded_at       TIMESTAMPTZ  NOT NULL DEFAULT now(),
    CONSTRAINT pk_evidence_ab_arm_outcome PRIMARY KEY (ab_outcome_id),
    CONSTRAINT fk_evidence_ab_arm_outcome_task
        FOREIGN KEY (task_identity_id)
        REFERENCES evidence_task_identity (task_identity_id),
    CONSTRAINT fk_evidence_ab_arm_outcome_config
        FOREIGN KEY (config_version)
        REFERENCES evidence_config_window (config_version),
    CONSTRAINT uq_evidence_ab_arm_outcome_correlation_arm
        UNIQUE (correlation_id, ab_arm),
    CONSTRAINT ck_evidence_ab_arm_outcome_arm CHECK (
        ab_arm IN ('control', 'treatment')
    ),
    CONSTRAINT ck_evidence_ab_arm_outcome_duration CHECK (duration_ms >= 0),
    CONSTRAINT ck_evidence_ab_arm_outcome_outcome CHECK (
        outcome IN ('completed', 'failed', 'cancelled')
    )
);

CREATE INDEX ix_evidence_ab_arm_outcome_correlation
    ON evidence_ab_arm_outcome (correlation_id);

CREATE INDEX ix_evidence_ab_arm_outcome_config_recorded
    ON evidence_ab_arm_outcome (config_version, recorded_at);

CREATE INDEX ix_evidence_ab_arm_outcome_task
    ON evidence_ab_arm_outcome (task_identity_id);
