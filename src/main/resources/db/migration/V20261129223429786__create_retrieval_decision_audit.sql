-- Retrieval decision audit: one row per retrieval run, one row per selected slot.
-- Version reserved by the orchestrator; do not renumber.

CREATE TABLE IF NOT EXISTS retrieval_run (
    run_id            VARCHAR(64)  NOT NULL,
    query_hash        CHAR(64)     NOT NULL,
    tie_break         VARCHAR(32)  NOT NULL,
    status            VARCHAR(16)  NOT NULL,
    failed_slot_id    VARCHAR(32)  NULL,
    degraded_reason   VARCHAR(255) NULL,
    created_at        TIMESTAMPTZ  NOT NULL DEFAULT now(),
    CONSTRAINT pk_retrieval_run PRIMARY KEY (run_id),
    CONSTRAINT ck_retrieval_run_status
        CHECK (status IN ('COMPLETED', 'DEGRADED')),
    CONSTRAINT ck_retrieval_run_tie_break
        CHECK (tie_break IN ('EFFECTIVE_WEIGHT_DESC', 'SLOT_ID_ASC', 'RECENCY_DESC')),
    CONSTRAINT ck_retrieval_run_degraded
        CHECK ((status = 'DEGRADED') = (failed_slot_id IS NOT NULL))
);

CREATE INDEX IF NOT EXISTS ix_retrieval_run_created_at
    ON retrieval_run (created_at);

CREATE TABLE IF NOT EXISTS retrieval_selection (
    run_id            VARCHAR(64)  NOT NULL,
    slot_id           VARCHAR(32)  NOT NULL,
    effective_weight  NUMERIC(6,4) NOT NULL,
    rank              INTEGER      NOT NULL,
    created_at        TIMESTAMPTZ  NOT NULL DEFAULT now(),
    CONSTRAINT pk_retrieval_selection PRIMARY KEY (run_id, slot_id),
    CONSTRAINT fk_retrieval_selection_run
        FOREIGN KEY (run_id) REFERENCES retrieval_run (run_id) ON DELETE CASCADE,
    CONSTRAINT ck_retrieval_selection_weight
        CHECK (effective_weight >= 0 AND effective_weight <= 8.0),
    CONSTRAINT ck_retrieval_selection_rank
        CHECK (rank >= 1)
);

-- Weight-ordered read path for "all selections for a run, in weight order".
CREATE INDEX IF NOT EXISTS ix_retrieval_selection_run_weight
    ON retrieval_selection (run_id, effective_weight DESC, slot_id ASC);

-- Retention purge: delete expired runs; children go first so no FK is ever
-- left dangling, and newer runs are untouched by the window predicate.
CREATE OR REPLACE FUNCTION purge_retrieval_runs(retention_days INTEGER)
RETURNS INTEGER
LANGUAGE plpgsql
AS $$
DECLARE
    purged INTEGER;
BEGIN
    IF retention_days IS NULL OR retention_days < 1 THEN
        RAISE EXCEPTION 'retention_days must be a positive integer';
    END IF;

    DELETE FROM retrieval_selection s
     WHERE s.run_id IN (
           SELECT r.run_id FROM retrieval_run r
            WHERE r.created_at < now() - make_interval(days => retention_days));

    DELETE FROM retrieval_run r
     WHERE r.created_at < now() - make_interval(days => retention_days);

    GET DIAGNOSTICS purged = ROW_COUNT;
    RETURN purged;
END;
$$;
