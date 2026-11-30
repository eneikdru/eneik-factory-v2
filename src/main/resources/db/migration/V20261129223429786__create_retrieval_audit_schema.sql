-- Retrieval decision audit: one row per retrieval run, one row per selected slot.
-- Version reserved by the orchestrator; do not renumber.

CREATE TABLE retrieval_run (
    run_id            VARCHAR(64)  NOT NULL,
    query_text        VARCHAR(1024),
    degraded          BOOLEAN      NOT NULL DEFAULT FALSE,
    failed_slot_id    VARCHAR(32),
    selection_count   INTEGER      NOT NULL DEFAULT 0,
    created_at        TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT pk_retrieval_run PRIMARY KEY (run_id),
    CONSTRAINT ck_retrieval_run_selection_count CHECK (selection_count >= 0),
    CONSTRAINT ck_retrieval_run_failed_slot CHECK (
        (degraded = FALSE AND failed_slot_id IS NULL)
        OR (degraded = TRUE AND failed_slot_id IS NOT NULL)
    )
);

CREATE INDEX ix_retrieval_run_created_at ON retrieval_run (created_at);

CREATE TABLE retrieval_selection (
    selection_id      BIGINT       NOT NULL AUTO_INCREMENT,
    run_id            VARCHAR(64)  NOT NULL,
    slot_id           VARCHAR(32)  NOT NULL,
    effective_weight  DECIMAL(6,3) NOT NULL,
    tie_break         VARCHAR(64)  NOT NULL,
    selection_rank    INTEGER      NOT NULL,
    created_at        TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT pk_retrieval_selection PRIMARY KEY (selection_id),
    CONSTRAINT fk_retrieval_selection_run FOREIGN KEY (run_id)
        REFERENCES retrieval_run (run_id) ON DELETE CASCADE,
    CONSTRAINT uq_retrieval_selection_run_slot UNIQUE (run_id, slot_id),
    CONSTRAINT ck_retrieval_selection_weight CHECK (effective_weight >= 0.000 AND effective_weight <= 8.000),
    CONSTRAINT ck_retrieval_selection_rank CHECK (selection_rank >= 0)
);

CREATE INDEX ix_retrieval_selection_run_weight
    ON retrieval_selection (run_id, effective_weight DESC, selection_rank ASC);
