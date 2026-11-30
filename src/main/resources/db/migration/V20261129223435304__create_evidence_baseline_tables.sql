-- Evidence baseline: pool dispatch attempts and Shadow A/B arm outcomes.
-- BARCAN-TAG-08 · measurement storage for scoring and calibration.
-- Reserved version V20261129223435304 (orchestrator-assigned, unique by construction).

CREATE TABLE IF NOT EXISTS evidence_task_identity (
    task_identity   VARCHAR(128) PRIMARY KEY,
    task_input_ref  VARCHAR(256) NOT NULL,
    created_at      TIMESTAMPTZ  NOT NULL DEFAULT now()
);

CREATE TABLE IF NOT EXISTS evidence_configuration_window (
    config_version  VARCHAR(64)  PRIMARY KEY,
    window_started_at TIMESTAMPTZ NOT NULL,
    window_closed_at  TIMESTAMPTZ NULL,
    CONSTRAINT chk_config_window_order
        CHECK (window_closed_at IS NULL OR window_closed_at >= window_started_at)
);

CREATE TABLE IF NOT EXISTS evidence_dispatch_attempt (
    attempt_id      BIGSERIAL    PRIMARY KEY,
    task_identity   VARCHAR(128) NOT NULL,
    worker_id       VARCHAR(128) NOT NULL,
    attempt_ordinal INTEGER      NOT NULL,
    outcome         VARCHAR(32)  NOT NULL,
    duration_millis BIGINT       NOT NULL,
    config_version  VARCHAR(64)  NOT NULL,
    started_at      TIMESTAMPTZ  NOT NULL,
    finished_at     TIMESTAMPTZ  NOT NULL,
    CONSTRAINT fk_dispatch_task_identity
        FOREIGN KEY (task_identity) REFERENCES evidence_task_identity (task_identity),
    CONSTRAINT fk_dispatch_config_version
        FOREIGN KEY (config_version) REFERENCES evidence_configuration_window (config_version),
    CONSTRAINT chk_dispatch_outcome
        CHECK (outcome IN ('COMPLETED', 'FAILED', 'REQUEUED')),
    CONSTRAINT chk_dispatch_duration_non_negative
        CHECK (duration_millis >= 0),
    CONSTRAINT chk_dispatch_attempt_ordinal_positive
        CHECK (attempt_ordinal >= 1),
    CONSTRAINT chk_dispatch_time_order
        CHECK (finished_at >= started_at),
    CONSTRAINT uq_dispatch_task_ordinal
        UNIQUE (task_identity, attempt_ordinal)
);

CREATE INDEX IF NOT EXISTS idx_dispatch_task_identity
    ON evidence_dispatch_attempt (task_identity);
CREATE INDEX IF NOT EXISTS idx_dispatch_config_version
    ON evidence_dispatch_attempt (config_version);

CREATE TABLE IF NOT EXISTS evidence_ab_arm_outcome (
    arm_outcome_id  BIGSERIAL    PRIMARY KEY,
    correlation_id  VARCHAR(128) NOT NULL,
    arm             VARCHAR(16)  NOT NULL,
    task_identity   VARCHAR(128) NOT NULL,
    task_input_ref  VARCHAR(256) NOT NULL,
    worker_id       VARCHAR(128) NOT NULL,
    outcome         VARCHAR(32)  NOT NULL,
    duration_millis BIGINT       NOT NULL,
    config_version  VARCHAR(64)  NOT NULL,
    recorded_at     TIMESTAMPTZ  NOT NULL DEFAULT now(),
    CONSTRAINT fk_ab_task_identity
        FOREIGN KEY (task_identity) REFERENCES evidence_task_identity (task_identity),
    CONSTRAINT fk_ab_config_version
        FOREIGN KEY (config_version) REFERENCES evidence_configuration_window (config_version),
    CONSTRAINT chk_ab_arm
        CHECK (arm IN ('CONTROL', 'TREATMENT')),
    CONSTRAINT chk_ab_outcome
        CHECK (outcome IN ('COMPLETED', 'FAILED')),
    CONSTRAINT chk_ab_duration_non_negative
        CHECK (duration_millis >= 0),
    CONSTRAINT uq_ab_correlation_arm
        UNIQUE (correlation_id, arm)
);

CREATE INDEX IF NOT EXISTS idx_ab_correlation_id
    ON evidence_ab_arm_outcome (correlation_id);
CREATE INDEX IF NOT EXISTS idx_ab_config_version
    ON evidence_ab_arm_outcome (config_version);

-- Both arms of one Shadow A/B run must reference the identical task input.
CREATE OR REPLACE FUNCTION evidence_ab_arm_input_ref_guard()
RETURNS TRIGGER AS $$
BEGIN
    IF EXISTS (
        SELECT 1 FROM evidence_ab_arm_outcome other
        WHERE other.correlation_id = NEW.correlation_id
          AND other.arm <> NEW.arm
          AND other.task_input_ref <> NEW.task_input_ref
    ) THEN
        RAISE EXCEPTION
            'A/B arms for correlation_id % must share the same task_input_ref',
            NEW.correlation_id;
    END IF;
    RETURN NEW;
END;
$$ LANGUAGE plpgsql;

DROP TRIGGER IF EXISTS trg_ab_arm_input_ref_guard ON evidence_ab_arm_outcome;
CREATE TRIGGER trg_ab_arm_input_ref_guard
    BEFORE INSERT OR UPDATE ON evidence_ab_arm_outcome
    FOR EACH ROW EXECUTE FUNCTION evidence_ab_arm_input_ref_guard();
