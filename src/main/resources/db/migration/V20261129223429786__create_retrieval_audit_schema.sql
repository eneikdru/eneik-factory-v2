-- Retrieval decision audit: one header row per retrieval run, one row per selected slot.
-- Weights are stored as NUMERIC so no floating-point drift can enter the audit trail.

CREATE TABLE retrieval_run (
    run_id            VARCHAR(64)  PRIMARY KEY,
    query_text        TEXT         NOT NULL,
    tie_break         VARCHAR(64)  NOT NULL,
    degraded          BOOLEAN      NOT NULL DEFAULT FALSE,
    failed_slot_id    VARCHAR(32),
    created_at        TIMESTAMPTZ  NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT retrieval_run_failed_slot_consistency
        CHECK ((degraded = FALSE AND failed_slot_id IS NULL)
            OR (degraded = TRUE  AND failed_slot_id IS NOT NULL))
);

CREATE TABLE retrieval_selection (
    run_id            VARCHAR(64)   NOT NULL,
    slot_id           VARCHAR(32)   NOT NULL,
    entity_id         VARCHAR(32)   NOT NULL,
    effective_weight  NUMERIC(10,4) NOT NULL,
    rank              INTEGER       NOT NULL,
    created_at        TIMESTAMPTZ   NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT retrieval_selection_pk PRIMARY KEY (run_id, slot_id),
    CONSTRAINT retrieval_selection_run_fk
        FOREIGN KEY (run_id) REFERENCES retrieval_run (run_id) ON DELETE CASCADE,
    CONSTRAINT retrieval_selection_weight_non_negative CHECK (effective_weight >= 0),
    CONSTRAINT retrieval_selection_rank_positive CHECK (rank > 0)
);

CREATE INDEX retrieval_selection_run_weight_idx
    ON retrieval_selection (run_id, effective_weight DESC, slot_id ASC);

CREATE INDEX retrieval_run_created_at_idx
    ON retrieval_run (created_at);
