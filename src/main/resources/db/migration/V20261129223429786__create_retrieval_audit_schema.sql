-- Retrieval audit schema: persist every retrieval decision for calibration and A/B comparison.
-- BARCAN-TAG-08: durable, typed storage; weights stored as NUMERIC so no float drift on read.

CREATE TABLE IF NOT EXISTS retrieval_run (
    run_id            VARCHAR(64)  PRIMARY KEY,
    query_text        TEXT         NOT NULL,
    tie_break         VARCHAR(64)  NOT NULL,
    degraded          BOOLEAN      NOT NULL DEFAULT FALSE,
    failed_slot_id    VARCHAR(64),
    created_at        TIMESTAMPTZ  NOT NULL DEFAULT now()
);

CREATE TABLE IF NOT EXISTS retrieval_selection (
    selection_id      BIGSERIAL    PRIMARY KEY,
    run_id            VARCHAR(64)  NOT NULL REFERENCES retrieval_run (run_id) ON DELETE CASCADE,
    slot_id           VARCHAR(64)  NOT NULL,
    entity_id         VARCHAR(64)  NOT NULL,
    effective_weight  NUMERIC(6,4) NOT NULL,
    rank_position     INTEGER      NOT NULL,
    created_at        TIMESTAMPTZ  NOT NULL DEFAULT now(),
    CONSTRAINT uq_retrieval_selection_run_slot UNIQUE (run_id, slot_id),
    CONSTRAINT ck_retrieval_selection_weight_nonneg CHECK (effective_weight >= 0),
    CONSTRAINT ck_retrieval_selection_rank_positive CHECK (rank_position > 0)
);

CREATE INDEX IF NOT EXISTS ix_retrieval_selection_run_weight
    ON retrieval_selection (run_id, effective_weight DESC, rank_position ASC);

CREATE INDEX IF NOT EXISTS ix_retrieval_run_created_at
    ON retrieval_run (created_at);

-- Retention: purge runs older than the window. Selections follow via ON DELETE CASCADE,
-- so newer runs keep intact referential integrity.
CREATE OR REPLACE FUNCTION purge_retrieval_runs(retention_days INTEGER)
RETURNS INTEGER AS $$
DECLARE
    removed INTEGER;
BEGIN
    IF retention_days IS NULL OR retention_days < 1 THEN
        RAISE EXCEPTION 'retention_days must be >= 1, got %', retention_days;
    END IF;
    WITH deleted AS (
        DELETE FROM retrieval_run
        WHERE created_at < now() - make_interval(days => retention_days)
        RETURNING 1
    )
    SELECT count(*) INTO removed FROM deleted;
    RETURN removed;
END;
$$ LANGUAGE plpgsql;
