-- Evidence baseline: pool dispatch attempts, Shadow A/B arm outcomes and
-- configuration windows. Backs the measurement-evidence JTBD: every pool
-- dispatch and A/B outcome is stored together with the configuration version
-- that was in force, so scoring and calibration read evidence, not impressions.

CREATE TABLE IF NOT EXISTS evidence_configuration_window (
    config_version  VARCHAR(128) PRIMARY KEY,
    opened_at       TIMESTAMPTZ  NOT NULL,
    closed_at       TIMESTAMPTZ,
    CONSTRAINT evidence_configuration_window_closed_after_open
        CHECK (closed_at IS NULL OR closed_at >= opened_at)
);

CREATE TABLE IF NOT EXISTS evidence_dispatch_attempt (
    attempt_id      VARCHAR(128) PRIMARY KEY,
    task_identity   VARCHAR(128) NOT NULL,
    worker_id       VARCHAR(128) NOT NULL,
    config_version  VARCHAR(128) NOT NULL,
    attempt_no      INTEGER      NOT NULL,
    started_at      TIMESTAMPTZ  NOT NULL,
    finished_at     TIMESTAMPTZ,
    duration_millis BIGINT,
    outcome         VARCHAR(16)  NOT NULL,
    CONSTRAINT evidence_dispatch_attempt_config_fk
        FOREIGN KEY (config_version)
        REFERENCES evidence_configuration_window (config_version),
    CONSTRAINT evidence_dispatch_attempt_outcome_chk
        CHECK (outcome IN ('SUCCEEDED', 'FAILED', 'REQUEUED')),
    CONSTRAINT evidence_dispatch_attempt_no_chk
        CHECK (attempt_no >= 1),
    CONSTRAINT evidence_dispatch_attempt_duration_chk
        CHECK (duration_millis IS NULL OR duration_millis >= 0),
    CONSTRAINT evidence_dispatch_attempt_finished_after_start
        CHECK (finished_at IS NULL OR finished_at >= started_at),
    CONSTRAINT evidence_dispatch_attempt_identity_no_uq
        UNIQUE (task_identity, attempt_no)
);

CREATE INDEX IF NOT EXISTS evidence_dispatch_attempt_config_idx
    ON evidence_dispatch_attempt (config_version, started_at);

CREATE INDEX IF NOT EXISTS evidence_dispatch_attempt_identity_idx
    ON evidence_dispatch_attempt (task_identity, attempt_no);

CREATE TABLE IF NOT EXISTS evidence_ab_arm_outcome (
    correlation_id  VARCHAR(128) NOT NULL,
    arm             VARCHAR(16)  NOT NULL,
    attempt_id      VARCHAR(128) NOT NULL,
    task_input_ref  VARCHAR(256) NOT NULL,
    outcome         VARCHAR(16)  NOT NULL,
    recorded_at     TIMESTAMPTZ  NOT NULL,
    CONSTRAINT evidence_ab_arm_outcome_attempt_fk
        FOREIGN KEY (attempt_id)
        REFERENCES evidence_dispatch_attempt (attempt_id),
    CONSTRAINT evidence_ab_arm_outcome_arm_chk
        CHECK (arm IN ('CONTROL', 'TREATMENT')),
    CONSTRAINT evidence_ab_arm_outcome_outcome_chk
        CHECK (outcome IN ('SUCCEEDED', 'FAILED')),
    CONSTRAINT evidence_ab_arm_outcome_correlation_arm_uq
        UNIQUE (correlation_id, arm),
    CONSTRAINT evidence_ab_arm_outcome_attempt_uq
        UNIQUE (attempt_id)
);

CREATE INDEX IF NOT EXISTS evidence_ab_arm_outcome_correlation_idx
    ON evidence_ab_arm_outcome (correlation_id);
