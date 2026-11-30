-- Evidence baseline schema: pool dispatch telemetry and Shadow A/B outcomes.
-- Every dispatch attempt is stored with the configuration version in force so that
-- scoring and calibration operate on recorded evidence rather than impressions.

-- A configuration window is a contiguous period during which one configuration
-- version was in force. Calibration may only query records belonging to a window
-- that has been closed (complete), never a partially observed one.
CREATE TABLE evidence_config_window (
    config_version   VARCHAR(64)  NOT NULL,
    window_started_at TIMESTAMP WITH TIME ZONE NOT NULL,
    window_closed_at  TIMESTAMP WITH TIME ZONE,
    is_complete      BOOLEAN      NOT NULL DEFAULT FALSE,
    CONSTRAINT pk_evidence_config_window PRIMARY KEY (config_version),
    CONSTRAINT ck_evidence_config_window_closed CHECK (
        (is_complete = FALSE AND window_closed_at IS NULL)
        OR (is_complete = TRUE AND window_closed_at IS NOT NULL
            AND window_closed_at >= window_started_at)
    )
);

-- One logical task identity. A task that is requeued after a worker failure keeps
-- the same identity, so all of its attempts remain linked to one row here.
CREATE TABLE evidence_task_identity (
    task_identity_id UUID         NOT NULL,
    task_input_ref   VARCHAR(255) NOT NULL,
    created_at       TIMESTAMP WITH TIME ZONE NOT NULL,
    CONSTRAINT pk_evidence_task_identity PRIMARY KEY (task_identity_id)
);

CREATE INDEX ix_evidence_task_identity_input_ref
    ON evidence_task_identity (task_input_ref);

-- One row per dispatch attempt (successful or failed).
--   * worker_id / duration / outcome record what happened;
--   * config_version records the configuration in force at dispatch time and is a
--     foreign key into the window table, so a calibration query can join on
--     is_complete = TRUE and never read a partial window;
--   * ab_correlation_id groups the two arms of one Shadow A/B run;
--   * task_input_ref is duplicated here (denormalized on purpose) so that the two
--     arms of an A/B run can be verified to share the identical task input
--     reference without a join, and so the reference is immutable per attempt.
CREATE TABLE evidence_dispatch_attempt (
    attempt_id        UUID         NOT NULL,
    task_identity_id  UUID         NOT NULL,
    attempt_number    INTEGER      NOT NULL,
    worker_id         VARCHAR(128) NOT NULL,
    duration_ms       BIGINT       NOT NULL,
    outcome           VARCHAR(32)  NOT NULL,
    config_version    VARCHAR(64)  NOT NULL,
    ab_correlation_id UUID,
    ab_arm            VARCHAR(16),
    task_input_ref    VARCHAR(255) NOT NULL,
    dispatched_at     TIMESTAMP WITH TIME ZONE NOT NULL,
    CONSTRAINT pk_evidence_dispatch_attempt PRIMARY KEY (attempt_id),
    CONSTRAINT fk_evidence_dispatch_attempt_task
        FOREIGN KEY (task_identity_id)
        REFERENCES evidence_task_identity (task_identity_id),
    CONSTRAINT fk_evidence_dispatch_attempt_config
        FOREIGN KEY (config_version)
        REFERENCES evidence_config_window (config_version),
    CONSTRAINT uq_evidence_dispatch_attempt_number
        UNIQUE (task_identity_id, attempt_number),
    CONSTRAINT ck_evidence_dispatch_attempt_duration CHECK (duration_ms >= 0),
    CONSTRAINT ck_evidence_dispatch_attempt_number CHECK (attempt_number >= 1),
    CONSTRAINT ck_evidence_dispatch_attempt_outcome CHECK (
        outcome IN ('COMPLETED', 'FAILED', 'TIMED_OUT', 'CANCELLED')
    ),
    CONSTRAINT ck_evidence_dispatch_attempt_ab_pair CHECK (
        (ab_correlation_id IS NULL AND ab_arm IS NULL)
        OR (ab_correlation_id IS NOT NULL AND ab_arm IN ('A', 'B'))
    )
);

CREATE INDEX ix_evidence_dispatch_attempt_task
    ON evidence_dispatch_attempt (task_identity_id);

CREATE INDEX ix_evidence_dispatch_attempt_config
    ON evidence_dispatch_attempt (config_version);

CREATE INDEX ix_evidence_dispatch_attempt_ab
    ON evidence_dispatch_attempt (ab_correlation_id)
    WHERE ab_correlation_id IS NOT NULL;
