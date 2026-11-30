-- Retrieval telemetry: persist every retrieval decision (selected slots, effective weights,
-- tie-break applied) so later calibration and A/B comparison have real evidence.
-- Version reserved by the orchestrator; do not renumber.

CREATE TABLE retrieval_run (
    id              BIGSERIAL    PRIMARY KEY,
    run_key         VARCHAR(128) NOT NULL,
    query_text      TEXT         NOT NULL,
    status          VARCHAR(16)  NOT NULL DEFAULT 'OK',
    degraded        BOOLEAN      NOT NULL DEFAULT FALSE,
    failed_slot_id  VARCHAR(32),
    tie_break       VARCHAR(64),
    created_at      TIMESTAMPTZ  NOT NULL DEFAULT now(),
    CONSTRAINT uq_retrieval_run_run_key UNIQUE (run_key),
    CONSTRAINT ck_retrieval_run_status CHECK (status IN ('OK', 'DEGRADED')),
    CONSTRAINT ck_retrieval_run_degraded_consistency CHECK (
        (degraded = FALSE AND status = 'OK' AND failed_slot_id IS NULL)
        OR
        (degraded = TRUE AND status = 'DEGRADED' AND failed_slot_id IS NOT NULL)
    )
);

CREATE INDEX ix_retrieval_run_created_at ON retrieval_run (created_at);

CREATE TABLE retrieval_selection (
    id               BIGSERIAL    PRIMARY KEY,
    run_id           BIGINT       NOT NULL,
    slot_id          VARCHAR(32)  NOT NULL,
    effective_weight NUMERIC(6,3) NOT NULL,
    tier             VARCHAR(8)   NOT NULL,
    rank_position    INTEGER      NOT NULL,
    created_at       TIMESTAMPTZ  NOT NULL DEFAULT now(),
    CONSTRAINT fk_retrieval_selection_run
        FOREIGN KEY (run_id) REFERENCES retrieval_run (id) ON DELETE CASCADE,
    CONSTRAINT uq_retrieval_selection_run_slot UNIQUE (run_id, slot_id),
    CONSTRAINT ck_retrieval_selection_weight CHECK (effective_weight >= 0),
    CONSTRAINT ck_retrieval_selection_tier CHECK (tier IN ('T1', 'T2', 'T3')),
    CONSTRAINT ck_retrieval_selection_rank CHECK (rank_position >= 0)
);

-- Serves the 'all selections for a run, in weight order' read path directly.
CREATE INDEX ix_retrieval_selection_run_weight
    ON retrieval_selection (run_id, effective_weight DESC, slot_id ASC);

-- Retention: purge runs older than the window. Selections follow via ON DELETE CASCADE,
-- so newer runs keep full referential integrity.
CREATE OR REPLACE FUNCTION purge_retrieval_runs_older_than(retention_days INTEGER)
RETURNS BIGINT
LANGUAGE plpgsql
AS $$
DECLARE
    deleted_count BIGINT;
BEGIN
    IF retention_days IS NULL OR retention_days < 0 THEN
        RAISE EXCEPTION 'retention_days must be a non-negative integer, got %', retention_days;
    END IF;

    WITH purged AS (
        DELETE FROM retrieval_run
        WHERE created_at < now() - make_interval(days => retention_days)
        RETURNING id
    )
    SELECT count(*) INTO deleted_count FROM purged;

    RETURN deleted_count;
END;
$$;
