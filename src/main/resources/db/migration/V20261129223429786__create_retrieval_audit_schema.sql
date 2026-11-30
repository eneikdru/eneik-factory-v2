-- Retrieval audit schema: persists retrieval decisions for calibration and A/B comparison.
-- One row per retrieval run; child rows capture each selected slot with its effective weight
-- and the tie-break applied, so later calibration and A/B comparison have real evidence.

CREATE TABLE IF NOT EXISTS retrieval_run (
    run_id            VARCHAR(64)  NOT NULL,
    query_text        TEXT         NULL,
    degraded          BOOLEAN      NOT NULL DEFAULT FALSE,
    failed_slot_id    VARCHAR(64)  NULL,
    created_at        TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT pk_retrieval_run PRIMARY KEY (run_id)
);

CREATE TABLE IF NOT EXISTS retrieval_selection (
    selection_id      BIGINT       NOT NULL AUTO_INCREMENT,
    run_id            VARCHAR(64)  NOT NULL,
    slot_id           VARCHAR(64)  NOT NULL,
    effective_weight  DECIMAL(10,4) NOT NULL,
    tie_break         VARCHAR(64)  NULL,
    rank_position     INT          NOT NULL,
    created_at        TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT pk_retrieval_selection PRIMARY KEY (selection_id),
    CONSTRAINT fk_retrieval_selection_run FOREIGN KEY (run_id)
        REFERENCES retrieval_run (run_id) ON DELETE CASCADE
);

CREATE INDEX IF NOT EXISTS idx_retrieval_selection_run_weight
    ON retrieval_selection (run_id, effective_weight DESC, rank_position ASC);

CREATE INDEX IF NOT EXISTS idx_retrieval_run_created_at
    ON retrieval_run (created_at);
