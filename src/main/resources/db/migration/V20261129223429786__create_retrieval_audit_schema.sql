-- Retrieval decision audit schema.
-- Persists every retrieval run together with the selections it made, so that
-- later calibration and A/B comparison operate on real evidence rather than
-- reconstructed guesses.

CREATE TABLE retrieval_run (
    id              BIGSERIAL    PRIMARY KEY,
    run_key         VARCHAR(128) NOT NULL,
    query_text      TEXT         NOT NULL,
    status          VARCHAR(16)  NOT NULL DEFAULT 'COMPLETED',
    failed_slot_id  VARCHAR(64),
    created_at      TIMESTAMPTZ  NOT NULL DEFAULT now(),
    CONSTRAINT uq_retrieval_run_run_key UNIQUE (run_key),
    CONSTRAINT ck_retrieval_run_status
        CHECK (status IN ('COMPLETED', 'DEGRADED')),
    CONSTRAINT ck_retrieval_run_degraded_has_failed_slot
        CHECK (status <> 'DEGRADED' OR failed_slot_id IS NOT NULL)
);

CREATE INDEX ix_retrieval_run_created_at
    ON retrieval_run (created_at);

CREATE TABLE retrieval_selection (
    id                BIGSERIAL      PRIMARY KEY,
    run_id            BIGINT         NOT NULL,
    slot_id           VARCHAR(64)    NOT NULL,
    effective_weight  NUMERIC(12, 6) NOT NULL,
    tie_break         VARCHAR(64)    NOT NULL,
    rank_position     INTEGER        NOT NULL,
    created_at        TIMESTAMPTZ    NOT NULL DEFAULT now(),
    CONSTRAINT fk_retrieval_selection_run
        FOREIGN KEY (run_id) REFERENCES retrieval_run (id) ON DELETE CASCADE,
    CONSTRAINT uq_retrieval_selection_run_slot UNIQUE (run_id, slot_id),
    CONSTRAINT ck_retrieval_selection_rank_positive CHECK (rank_position > 0)
);

-- Weight-ordered retrieval for a single run is served by one index scan.
CREATE INDEX ix_retrieval_selection_run_weight
    ON retrieval_selection (run_id, effective_weight DESC, slot_id);
