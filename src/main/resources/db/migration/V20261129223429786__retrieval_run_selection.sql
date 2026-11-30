-- Retrieval telemetry: one row per retrieval run, one row per selected slot.
-- Version reserved by the orchestrator; do not renumber.

CREATE TABLE retrieval_run (
    run_id            VARCHAR(64)  NOT NULL,
    query_hash        CHAR(64)     NOT NULL,
    status            VARCHAR(16)  NOT NULL,
    failed_slot_id    VARCHAR(32)  NULL,
    created_at        TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT pk_retrieval_run PRIMARY KEY (run_id),
    CONSTRAINT ck_retrieval_run_status
        CHECK (status IN ('COMPLETED', 'DEGRADED')),
    CONSTRAINT ck_retrieval_run_degraded_has_slot
        CHECK ((status = 'DEGRADED' AND failed_slot_id IS NOT NULL)
            OR (status = 'COMPLETED' AND failed_slot_id IS NULL))
);

CREATE INDEX ix_retrieval_run_created_at ON retrieval_run (created_at);

CREATE TABLE retrieval_selection (
    selection_id      BIGINT       NOT NULL AUTO_INCREMENT,
    run_id            VARCHAR(64)  NOT NULL,
    slot_id           VARCHAR(32)  NOT NULL,
    effective_weight  NUMERIC(6,3) NOT NULL,
    tie_break         VARCHAR(32)  NOT NULL,
    selection_rank    INTEGER      NOT NULL,
    CONSTRAINT pk_retrieval_selection PRIMARY KEY (selection_id),
    CONSTRAINT fk_retrieval_selection_run
        FOREIGN KEY (run_id) REFERENCES retrieval_run (run_id)
        ON DELETE CASCADE,
    CONSTRAINT uq_retrieval_selection_run_slot UNIQUE (run_id, slot_id),
    CONSTRAINT ck_retrieval_selection_weight
        CHECK (effective_weight >= 0.000 AND effective_weight <= 8.000),
    CONSTRAINT ck_retrieval_selection_tie_break
        CHECK (tie_break IN ('NONE', 'WEIGHT', 'RECENCY', 'SLOT_ID')),
    CONSTRAINT ck_retrieval_selection_rank
        CHECK (selection_rank >= 0)
);

CREATE INDEX ix_retrieval_selection_run_weight
    ON retrieval_selection (run_id, effective_weight DESC, slot_id ASC);
