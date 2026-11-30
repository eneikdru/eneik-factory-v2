-- Retrieval decision audit: one row per retrieval run, one row per selected slot.
-- Weights are stored as exact NUMERIC so ordering and A/B comparison are reproducible.

CREATE TABLE retrieval_run (
    run_id          VARCHAR(64)  NOT NULL,
    query_hash      CHAR(64)     NOT NULL,
    tie_break       VARCHAR(32)  NOT NULL,
    status          VARCHAR(16)  NOT NULL,
    degraded_reason VARCHAR(255),
    created_at      TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT pk_retrieval_run PRIMARY KEY (run_id),
    CONSTRAINT ck_retrieval_run_status CHECK (status IN ('COMPLETE', 'DEGRADED')),
    CONSTRAINT ck_retrieval_run_tie_break CHECK (tie_break IN ('EFFECTIVE_WEIGHT_DESC', 'SLOT_ID_ASC', 'RECENCY_DESC'))
);

CREATE TABLE retrieval_selection (
    selection_id     BIGINT       NOT NULL AUTO_INCREMENT,
    run_id           VARCHAR(64)  NOT NULL,
    slot_id          VARCHAR(16)  NOT NULL,
    effective_weight NUMERIC(6,3) NOT NULL,
    rank_position    INTEGER      NOT NULL,
    load_failed      BOOLEAN      NOT NULL DEFAULT FALSE,
    CONSTRAINT pk_retrieval_selection PRIMARY KEY (selection_id),
    CONSTRAINT fk_retrieval_selection_run FOREIGN KEY (run_id)
        REFERENCES retrieval_run (run_id) ON DELETE CASCADE,
    CONSTRAINT uq_retrieval_selection_run_slot UNIQUE (run_id, slot_id),
    CONSTRAINT ck_retrieval_selection_weight CHECK (effective_weight >= 0),
    CONSTRAINT ck_retrieval_selection_rank CHECK (rank_position >= 0)
);

-- Serves the "all selections for a run, in weight order" read path.
CREATE INDEX ix_retrieval_selection_run_weight
    ON retrieval_selection (run_id, effective_weight DESC, slot_id ASC);

-- Serves retention purge by age.
CREATE INDEX ix_retrieval_run_created_at
    ON retrieval_run (created_at);
