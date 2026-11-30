-- Retrieval decision audit: one row per retrieval run, one row per selected slot.
-- Version reserved by the orchestrator; do not renumber.

CREATE TABLE IF NOT EXISTS retrieval_run (
    run_id            VARCHAR(64)  PRIMARY KEY,
    query_text        TEXT         NOT NULL,
    tie_break         VARCHAR(64)  NOT NULL,
    status            VARCHAR(16)  NOT NULL,
    failed_slot_id    VARCHAR(64),
    created_at        TIMESTAMPTZ  NOT NULL DEFAULT now(),
    CONSTRAINT ck_retrieval_run_status
        CHECK (status IN ('COMPLETED', 'DEGRADED')),
    CONSTRAINT ck_retrieval_run_degraded_has_failed_slot
        CHECK (status <> 'DEGRADED' OR failed_slot_id IS NOT NULL)
);

CREATE TABLE IF NOT EXISTS retrieval_selection (
    selection_id      BIGSERIAL    PRIMARY KEY,
    run_id            VARCHAR(64)  NOT NULL,
    slot_id           VARCHAR(64)  NOT NULL,
    entity_id         VARCHAR(64)  NOT NULL,
    effective_weight  NUMERIC(10, 4) NOT NULL,
    rank_position     INTEGER      NOT NULL,
    created_at        TIMESTAMPTZ  NOT NULL DEFAULT now(),
    CONSTRAINT fk_retrieval_selection_run
        FOREIGN KEY (run_id) REFERENCES retrieval_run (run_id) ON DELETE CASCADE,
    CONSTRAINT uq_retrieval_selection_run_slot
        UNIQUE (run_id, slot_id),
    CONSTRAINT ck_retrieval_selection_weight_non_negative
        CHECK (effective_weight >= 0),
    CONSTRAINT ck_retrieval_selection_rank_positive
        CHECK (rank_position > 0)
);

-- Serves the "all selections for a run, in weight order" read path.
CREATE INDEX IF NOT EXISTS ix_retrieval_selection_run_weight
    ON retrieval_selection (run_id, effective_weight DESC, rank_position ASC);

-- Serves retention purge by age.
CREATE INDEX IF NOT EXISTS ix_retrieval_run_created_at
    ON retrieval_run (created_at);
