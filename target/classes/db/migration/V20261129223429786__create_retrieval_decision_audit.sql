-- Retrieval decision audit schema.
-- Persists every retrieval run together with the slots it selected, the effective
-- weight each slot carried at selection time, and the tie-break that resolved
-- ordering. Failed slot loads are recorded as child rows and mark the run
-- degraded rather than failed, so a partially-successful run still yields
-- calibration evidence.

CREATE TABLE retrieval_run (
    run_id            UUID         NOT NULL,
    query_hash        CHAR(64)     NOT NULL,
    tie_break_applied VARCHAR(64)  NOT NULL,
    status            VARCHAR(16)  NOT NULL,
    created_at        TIMESTAMPTZ  NOT NULL DEFAULT now(),
    CONSTRAINT pk_retrieval_run PRIMARY KEY (run_id),
    CONSTRAINT ck_retrieval_run_status
        CHECK (status IN ('completed', 'degraded')),
    CONSTRAINT ck_retrieval_run_query_hash
        CHECK (query_hash ~ '^[0-9a-f]{64}$')
);

CREATE INDEX ix_retrieval_run_created_at
    ON retrieval_run (created_at);

CREATE TABLE retrieval_selection (
    selection_id     BIGSERIAL    NOT NULL,
    run_id           UUID         NOT NULL,
    slot_id          VARCHAR(32)  NOT NULL,
    effective_weight DOUBLE PRECISION NOT NULL,
    rank             INTEGER      NOT NULL,
    created_at       TIMESTAMPTZ  NOT NULL DEFAULT now(),
    CONSTRAINT pk_retrieval_selection PRIMARY KEY (selection_id),
    CONSTRAINT fk_retrieval_selection_run
        FOREIGN KEY (run_id) REFERENCES retrieval_run (run_id)
        ON DELETE CASCADE,
    CONSTRAINT uq_retrieval_selection_run_slot UNIQUE (run_id, slot_id),
    CONSTRAINT ck_retrieval_selection_weight
        CHECK (effective_weight >= 0.0 AND effective_weight <= 8.0),
    CONSTRAINT ck_retrieval_selection_rank
        CHECK (rank >= 0)
);

-- Serves "all selections for a run, in weight order" without a sort step.
CREATE INDEX ix_retrieval_selection_run_weight
    ON retrieval_selection (run_id, effective_weight DESC, slot_id);

CREATE TABLE retrieval_slot_failure (
    failure_id       BIGSERIAL    NOT NULL,
    run_id           UUID         NOT NULL,
    slot_id          VARCHAR(32)  NOT NULL,
    reason           VARCHAR(255) NOT NULL,
    created_at       TIMESTAMPTZ  NOT NULL DEFAULT now(),
    CONSTRAINT pk_retrieval_slot_failure PRIMARY KEY (failure_id),
    CONSTRAINT fk_retrieval_slot_failure_run
        FOREIGN KEY (run_id) REFERENCES retrieval_run (run_id)
        ON DELETE CASCADE,
    CONSTRAINT uq_retrieval_slot_failure_run_slot UNIQUE (run_id, slot_id)
);

CREATE INDEX ix_retrieval_slot_failure_run
    ON retrieval_slot_failure (run_id);

-- Retention purge: removes runs older than the supplied window together with
-- their dependent selections and failures. Children are deleted first so the
-- operation never violates referential integrity, and the whole purge runs in
-- one statement-level transaction. Newer runs are untouched.
CREATE OR REPLACE FUNCTION purge_retrieval_runs(retention INTERVAL)
RETURNS BIGINT
LANGUAGE plpgsql
AS $$
DECLARE
    purged BIGINT;
BEGIN
    WITH expired AS (
        SELECT run_id
        FROM retrieval_run
        WHERE created_at < now() - retention
    ),
    deleted_failures AS (
        DELETE FROM retrieval_slot_failure f
        USING expired e
        WHERE f.run_id = e.run_id
    ),
    deleted_selections AS (
        DELETE FROM retrieval_selection s
        USING expired e
        WHERE s.run_id = e.run_id
    )
    DELETE FROM retrieval_run r
    USING expired e
    WHERE r.run_id = e.run_id;

    GET DIAGNOSTICS purged = ROW_COUNT;
    RETURN purged;
END;
$$;
