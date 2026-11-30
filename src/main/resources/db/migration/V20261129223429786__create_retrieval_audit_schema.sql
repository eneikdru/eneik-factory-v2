-- Retrieval audit schema: persist every retrieval decision for calibration and A/B comparison.
-- Version reserved by the orchestrator; do not renumber.

CREATE TABLE IF NOT EXISTS retrieval_run (
    run_id            VARCHAR(64)  NOT NULL,
    query_text        TEXT         NOT NULL,
    tie_break_applied VARCHAR(64)  NOT NULL,
    degraded          BOOLEAN      NOT NULL DEFAULT FALSE,
    failed_slot_id    VARCHAR(32),
    created_at        TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT pk_retrieval_run PRIMARY KEY (run_id),
    CONSTRAINT ck_retrieval_run_degraded_failed_slot
        CHECK ((degraded = FALSE AND failed_slot_id IS NULL)
            OR (degraded = TRUE  AND failed_slot_id IS NOT NULL))
);

CREATE INDEX IF NOT EXISTS ix_retrieval_run_created_at
    ON retrieval_run (created_at);

CREATE TABLE IF NOT EXISTS retrieval_selection (
    selection_id      BIGINT       NOT NULL AUTO_INCREMENT,
    run_id            VARCHAR(64)  NOT NULL,
    slot_id           VARCHAR(32)  NOT NULL,
    entity_code       VARCHAR(32)  NOT NULL,
    effective_weight  DECIMAL(6,3) NOT NULL,
    rank_position     INTEGER      NOT NULL,
    created_at        TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT pk_retrieval_selection PRIMARY KEY (selection_id),
    CONSTRAINT fk_retrieval_selection_run
        FOREIGN KEY (run_id) REFERENCES retrieval_run (run_id)
        ON DELETE CASCADE,
    CONSTRAINT uq_retrieval_selection_run_slot UNIQUE (run_id, slot_id),
    CONSTRAINT ck_retrieval_selection_weight_positive CHECK (effective_weight > 0),
    CONSTRAINT ck_retrieval_selection_rank_positive CHECK (rank_position > 0)
);

CREATE INDEX IF NOT EXISTS ix_retrieval_selection_run_weight
    ON retrieval_selection (run_id, effective_weight DESC, rank_position ASC);
