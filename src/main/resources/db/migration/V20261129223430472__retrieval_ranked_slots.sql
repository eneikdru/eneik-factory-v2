-- Ranked retrieval slots per orchestration run.
-- Read model backing the retrieval inspection endpoint: one row per ranked slot,
-- carrying the effective weight used for ranking and the tie-break ordinal.
CREATE TABLE retrieval_ranked_slot (
    id                BIGSERIAL    PRIMARY KEY,
    run_id            VARCHAR(64)  NOT NULL,
    slot_index        INTEGER      NOT NULL,
    entity_code       VARCHAR(32)  NOT NULL,
    tier_code         VARCHAR(16)  NOT NULL,
    base_weight       NUMERIC(6,3) NOT NULL,
    effective_weight  NUMERIC(6,3) NOT NULL,
    tie_break_ordinal INTEGER      NOT NULL,
    created_at        TIMESTAMPTZ  NOT NULL DEFAULT now(),
    CONSTRAINT uq_retrieval_ranked_slot_run_slot UNIQUE (run_id, slot_index)
);

CREATE INDEX idx_retrieval_ranked_slot_run_rank
    ON retrieval_ranked_slot (run_id, effective_weight DESC, tie_break_ordinal ASC);
