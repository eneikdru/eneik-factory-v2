-- Retrieval decision telemetry: one row per retrieval run, one row per selected slot.
-- Normalized to 3NF: run-level facts live only in retrieval_run, selection-level facts
-- only in retrieval_selection. No derived/duplicated weight columns.

CREATE TABLE retrieval_run (
    run_id            VARCHAR(64)  NOT NULL,
    query_hash        CHAR(64)     NOT NULL,
    tie_break         VARCHAR(32)  NOT NULL,
    status            VARCHAR(16)  NOT NULL,
    degraded_reason   VARCHAR(255),
    failed_slot_id    VARCHAR(64),
    created_at        TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT pk_retrieval_run PRIMARY KEY (run_id),
    CONSTRAINT ck_retrieval_run_status
        CHECK (status IN ('COMPLETED', 'DEGRADED')),
    CONSTRAINT ck_retrieval_run_tie_break
        CHECK (tie_break IN ('EFFECTIVE_WEIGHT_DESC', 'SLOT_ID_ASC', 'RECENCY_DESC')),
    -- A degraded run must name the slot that failed to load; a completed run must not.
    CONSTRAINT ck_retrieval_run_degraded
        CHECK (
            (status = 'DEGRADED' AND failed_slot_id IS NOT NULL)
            OR (status = 'COMPLETED' AND failed_slot_id IS NULL)
        )
);

CREATE TABLE retrieval_selection (
    selection_id      BIGINT       NOT NULL AUTO_INCREMENT,
    run_id            VARCHAR(64)  NOT NULL,
    slot_id           VARCHAR(64)  NOT NULL,
    effective_weight  DOUBLE       NOT NULL,
    rank_position     INTEGER      NOT NULL,
    created_at        TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT pk_retrieval_selection PRIMARY KEY (selection_id),
    CONSTRAINT fk_retrieval_selection_run
        FOREIGN KEY (run_id) REFERENCES retrieval_run (run_id)
        ON DELETE CASCADE,
    -- One slot may be selected at most once per run.
    CONSTRAINT uq_retrieval_selection_run_slot UNIQUE (run_id, slot_id),
    CONSTRAINT ck_retrieval_selection_weight
        CHECK (effective_weight >= 0.0),
    CONSTRAINT ck_retrieval_selection_rank
        CHECK (rank_position >= 0)
);

-- Serves the 'filter by run id, return selections in weight order' acceptance criterion
-- without a filesort.
CREATE INDEX ix_retrieval_selection_run_weight
    ON retrieval_selection (run_id, effective_weight DESC, slot_id ASC);

-- Serves retention purge by age.
CREATE INDEX ix_retrieval_run_created_at
    ON retrieval_run (created_at);
