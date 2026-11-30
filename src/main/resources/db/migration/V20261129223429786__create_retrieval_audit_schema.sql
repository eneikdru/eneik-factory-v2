-- Retrieval audit schema: persists every retrieval decision for calibration and A/B comparison.
-- Version reserved by the orchestrator; do not renumber.

CREATE TABLE IF NOT EXISTS retrieval_run (
    run_id            VARCHAR(64)  PRIMARY KEY,
    query_text        TEXT         NOT NULL,
    status            VARCHAR(16)  NOT NULL DEFAULT 'COMPLETED',
    tie_break         VARCHAR(64),
    created_at        TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT ck_retrieval_run_status
        CHECK (status IN ('COMPLETED', 'DEGRADED', 'FAILED'))
);

CREATE INDEX IF NOT EXISTS ix_retrieval_run_created_at
    ON retrieval_run (created_at);

CREATE TABLE IF NOT EXISTS retrieval_selection (
    selection_id      BIGINT       PRIMARY KEY AUTO_INCREMENT,
    run_id            VARCHAR(64)  NOT NULL,
    slot_id           VARCHAR(32)  NOT NULL,
    effective_weight  DECIMAL(10, 4) NOT NULL,
    rank_position     INTEGER      NOT NULL,
    created_at        TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT fk_retrieval_selection_run
        FOREIGN KEY (run_id) REFERENCES retrieval_run (run_id) ON DELETE CASCADE,
    CONSTRAINT uq_retrieval_selection_run_slot
        UNIQUE (run_id, slot_id),
    CONSTRAINT ck_retrieval_selection_weight
        CHECK (effective_weight >= 0)
);

CREATE INDEX IF NOT EXISTS ix_retrieval_selection_run_weight
    ON retrieval_selection (run_id, effective_weight DESC, slot_id);

CREATE TABLE IF NOT EXISTS retrieval_failed_slot (
    failure_id        BIGINT       PRIMARY KEY AUTO_INCREMENT,
    run_id            VARCHAR(64)  NOT NULL,
    slot_id           VARCHAR(32)  NOT NULL,
    reason            VARCHAR(255),
    created_at        TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT fk_retrieval_failed_slot_run
        FOREIGN KEY (run_id) REFERENCES retrieval_run (run_id) ON DELETE CASCADE,
    CONSTRAINT uq_retrieval_failed_slot_run_slot
        UNIQUE (run_id, slot_id)
);

CREATE INDEX IF NOT EXISTS ix_retrieval_failed_slot_run
    ON retrieval_failed_slot (run_id);
