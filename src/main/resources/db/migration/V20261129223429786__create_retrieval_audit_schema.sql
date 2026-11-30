-- Retrieval audit schema: one row per retrieval run, one row per selection.
-- A run whose slot load failed is stored with degraded = TRUE and the failed
-- slot id, so calibration can distinguish degraded evidence from clean evidence.

CREATE TABLE IF NOT EXISTS retrieval_run (
    run_id         VARCHAR(128) PRIMARY KEY,
    started_at     TIMESTAMP    NOT NULL,
    degraded       BOOLEAN      NOT NULL DEFAULT FALSE,
    failed_slot_id VARCHAR(64)
);

CREATE INDEX IF NOT EXISTS idx_retrieval_run_started_at
    ON retrieval_run (started_at);

CREATE TABLE IF NOT EXISTS retrieval_selection (
    run_id           VARCHAR(128)  NOT NULL,
    slot_id          VARCHAR(64)   NOT NULL,
    effective_weight DOUBLE PRECISION NOT NULL,
    tie_break        VARCHAR(64)   NOT NULL,
    selection_rank   INTEGER       NOT NULL,
    CONSTRAINT pk_retrieval_selection PRIMARY KEY (run_id, slot_id),
    CONSTRAINT fk_retrieval_selection_run
        FOREIGN KEY (run_id) REFERENCES retrieval_run (run_id)
        ON DELETE CASCADE
);

CREATE INDEX IF NOT EXISTS idx_retrieval_selection_run_weight
    ON retrieval_selection (run_id, effective_weight DESC, selection_rank ASC);
