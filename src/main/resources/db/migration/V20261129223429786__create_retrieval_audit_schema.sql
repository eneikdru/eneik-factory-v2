-- Retrieval audit schema: persists every retrieval run and its selections
-- for later calibration and A/B comparison.
-- Idempotent by construction: safe to re-apply, never re-creates existing tables.

CREATE TABLE IF NOT EXISTS retrieval_run (
    run_id          VARCHAR(64)  NOT NULL,
    started_at      TIMESTAMP    NOT NULL,
    completed_at    TIMESTAMP    NULL,
    degraded        BOOLEAN      NOT NULL DEFAULT FALSE,
    failed_slot_id  VARCHAR(64)  NULL,
    CONSTRAINT pk_retrieval_run PRIMARY KEY (run_id)
);

CREATE TABLE IF NOT EXISTS retrieval_selection (
    selection_id     BIGINT       NOT NULL AUTO_INCREMENT,
    run_id           VARCHAR(64)  NOT NULL,
    slot_id          VARCHAR(64)  NOT NULL,
    effective_weight DOUBLE       NOT NULL,
    tie_break        VARCHAR(64)  NOT NULL,
    selected_at      TIMESTAMP    NOT NULL,
    CONSTRAINT pk_retrieval_selection PRIMARY KEY (selection_id),
    CONSTRAINT fk_retrieval_selection_run
        FOREIGN KEY (run_id) REFERENCES retrieval_run (run_id)
        ON DELETE CASCADE
);

CREATE INDEX IF NOT EXISTS idx_retrieval_selection_run_weight
    ON retrieval_selection (run_id, effective_weight DESC, selection_id ASC);

CREATE INDEX IF NOT EXISTS idx_retrieval_run_completed_at
    ON retrieval_run (completed_at);
