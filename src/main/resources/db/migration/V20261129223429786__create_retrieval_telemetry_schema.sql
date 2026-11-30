-- Retrieval telemetry schema for audit and calibration.
-- Reserved Flyway version V20261129223429786 (orchestrator-assigned, unique by construction).

CREATE TABLE retrieval_run (
    run_id          UUID            NOT NULL,
    query_text      TEXT            NOT NULL,
    tie_break       VARCHAR(64)     NOT NULL,
    degraded        BOOLEAN         NOT NULL DEFAULT FALSE,
    created_at      TIMESTAMPTZ     NOT NULL DEFAULT now(),
    CONSTRAINT pk_retrieval_run PRIMARY KEY (run_id)
);

CREATE INDEX ix_retrieval_run_created_at
    ON retrieval_run (created_at);

CREATE TABLE retrieval_selection (
    selection_id    BIGSERIAL       NOT NULL,
    run_id          UUID            NOT NULL,
    slot_id         VARCHAR(32)     NOT NULL,
    effective_weight DOUBLE PRECISION NOT NULL,
    rank_position   INTEGER         NOT NULL,
    created_at      TIMESTAMPTZ     NOT NULL DEFAULT now(),
    CONSTRAINT pk_retrieval_selection PRIMARY KEY (selection_id),
    CONSTRAINT fk_retrieval_selection_run
        FOREIGN KEY (run_id) REFERENCES retrieval_run (run_id) ON DELETE CASCADE,
    CONSTRAINT uq_retrieval_selection_run_slot UNIQUE (run_id, slot_id),
    CONSTRAINT ck_retrieval_selection_weight_non_negative CHECK (effective_weight >= 0),
    CONSTRAINT ck_retrieval_selection_rank_positive CHECK (rank_position > 0)
);

CREATE INDEX ix_retrieval_selection_run_weight
    ON retrieval_selection (run_id, effective_weight DESC, rank_position ASC);

CREATE TABLE retrieval_failed_slot (
    failure_id      BIGSERIAL       NOT NULL,
    run_id          UUID            NOT NULL,
    slot_id         VARCHAR(32)     NOT NULL,
    reason          TEXT            NOT NULL,
    created_at      TIMESTAMPTZ     NOT NULL DEFAULT now(),
    CONSTRAINT pk_retrieval_failed_slot PRIMARY KEY (failure_id),
    CONSTRAINT fk_retrieval_failed_slot_run
        FOREIGN KEY (run_id) REFERENCES retrieval_run (run_id) ON DELETE CASCADE,
    CONSTRAINT uq_retrieval_failed_slot_run_slot UNIQUE (run_id, slot_id)
);

CREATE INDEX ix_retrieval_failed_slot_run
    ON retrieval_failed_slot (run_id);

-- Retention: purge runs older than the cutoff. Selections and failed slots are
-- removed by ON DELETE CASCADE, so newer runs keep full referential integrity.
CREATE OR REPLACE FUNCTION purge_retrieval_runs_before(cutoff TIMESTAMPTZ)
RETURNS BIGINT
LANGUAGE plpgsql
AS $$
DECLARE
    deleted_count BIGINT;
BEGIN
    WITH deleted AS (
        DELETE FROM retrieval_run
        WHERE created_at < cutoff
        RETURNING run_id
    )
    SELECT count(*) INTO deleted_count FROM deleted;
    RETURN deleted_count;
END;
$$;
