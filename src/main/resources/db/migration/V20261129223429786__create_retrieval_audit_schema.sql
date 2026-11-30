-- Retrieval audit schema: persist every retrieval decision for calibration and A/B comparison.
-- Version reserved by the orchestrator; do not renumber.

CREATE TABLE retrieval_run (
    run_id            VARCHAR(64)  NOT NULL,
    query_text        TEXT         NOT NULL,
    status            VARCHAR(16)  NOT NULL,
    degraded_reason   VARCHAR(255),
    failed_slot_id    VARCHAR(32),
    tie_break         VARCHAR(32)  NOT NULL,
    created_at        TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT pk_retrieval_run PRIMARY KEY (run_id),
    CONSTRAINT ck_retrieval_run_status CHECK (status IN ('COMPLETED', 'DEGRADED')),
    CONSTRAINT ck_retrieval_run_tie_break CHECK (tie_break IN ('EFFECTIVE_WEIGHT_DESC', 'SLOT_ID_ASC', 'INSERTION_ORDER')),
    CONSTRAINT ck_retrieval_run_degraded CHECK (
        (status = 'COMPLETED' AND failed_slot_id IS NULL)
        OR (status = 'DEGRADED' AND failed_slot_id IS NOT NULL)
    )
);

CREATE TABLE retrieval_selection (
    selection_id      BIGINT       NOT NULL AUTO_INCREMENT,
    run_id            VARCHAR(64)  NOT NULL,
    slot_id           VARCHAR(32)  NOT NULL,
    entity_id         VARCHAR(32)  NOT NULL,
    effective_weight  DECIMAL(6,3) NOT NULL,
    rank_position     INTEGER      NOT NULL,
    created_at        TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT pk_retrieval_selection PRIMARY KEY (selection_id),
    CONSTRAINT fk_retrieval_selection_run FOREIGN KEY (run_id)
        REFERENCES retrieval_run (run_id) ON DELETE CASCADE,
    CONSTRAINT uq_retrieval_selection_run_slot UNIQUE (run_id, slot_id),
    CONSTRAINT ck_retrieval_selection_weight CHECK (effective_weight >= 0.000),
    CONSTRAINT ck_retrieval_selection_rank CHECK (rank_position >= 0)
);

CREATE INDEX ix_retrieval_selection_run_weight
    ON retrieval_selection (run_id, effective_weight DESC, slot_id ASC);

CREATE INDEX ix_retrieval_run_created_at
    ON retrieval_run (created_at);
