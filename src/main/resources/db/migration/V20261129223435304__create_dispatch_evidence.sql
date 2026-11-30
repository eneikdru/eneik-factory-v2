-- Measurement storage for pool dispatch and Shadow A/B evidence.
-- Append-only evidence table: rows are never mutated except the single
-- RUNNING -> terminal transition, which is guarded atomically in SQL.

CREATE TABLE dispatch_attempt (
    id                  BIGSERIAL    PRIMARY KEY,
    task_identity       VARCHAR(128) NOT NULL,
    correlation_id      VARCHAR(128) NOT NULL,
    arm                 VARCHAR(16)  NOT NULL,
    worker_id           VARCHAR(128) NOT NULL,
    config_version      VARCHAR(64)  NOT NULL,
    input_reference     VARCHAR(256) NOT NULL,
    status              VARCHAR(16)  NOT NULL DEFAULT 'RUNNING',
    outcome             VARCHAR(32),
    started_at          TIMESTAMPTZ  NOT NULL,
    finished_at         TIMESTAMPTZ,
    duration_ms         BIGINT,
    CONSTRAINT dispatch_attempt_arm_chk
        CHECK (arm IN ('SINGLE', 'SHADOW_A', 'SHADOW_B')),
    CONSTRAINT dispatch_attempt_status_chk
        CHECK (status IN ('RUNNING', 'COMPLETED', 'FAILED', 'REQUEUED')),
    CONSTRAINT dispatch_attempt_outcome_chk
        CHECK (outcome IS NULL OR outcome IN ('SUCCESS', 'FAILURE', 'TIMEOUT', 'CANCELLED')),
    CONSTRAINT dispatch_attempt_duration_chk
        CHECK (duration_ms IS NULL OR duration_ms >= 0),
    CONSTRAINT dispatch_attempt_terminal_chk
        CHECK (
            (status = 'RUNNING' AND finished_at IS NULL AND duration_ms IS NULL AND outcome IS NULL)
            OR (status <> 'RUNNING' AND finished_at IS NOT NULL AND duration_ms IS NOT NULL)
        )
);

-- One task identity may have many attempts (requeue after worker failure);
-- they are linked by task_identity, which is why it is indexed.
CREATE INDEX dispatch_attempt_task_identity_idx
    ON dispatch_attempt (task_identity, started_at);

-- Calibration queries filter by configuration window.
CREATE INDEX dispatch_attempt_config_window_idx
    ON dispatch_attempt (config_version, started_at);

-- Shadow A/B: both arms share one correlation id and one input reference,
-- and each (correlation_id, arm) pair may be recorded at most once.
CREATE UNIQUE INDEX dispatch_attempt_shadow_pair_uidx
    ON dispatch_attempt (correlation_id, arm)
    WHERE arm IN ('SHADOW_A', 'SHADOW_B');

-- A Shadow A/B pair must reference the identical task input.
CREATE UNIQUE INDEX dispatch_attempt_shadow_input_uidx
    ON dispatch_attempt (correlation_id, input_reference)
    WHERE arm IN ('SHADOW_A', 'SHADOW_B');
