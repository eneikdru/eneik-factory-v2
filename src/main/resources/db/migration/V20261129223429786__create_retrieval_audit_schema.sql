-- Retrieval audit schema: persists every retrieval decision (selected slot ids,
-- effective weights, tie-break applied) plus degraded-run markers for failed
-- slot loads. Retention purge is referential-integrity safe: selections are
-- deleted before their parent run inside a single transaction.

CREATE TABLE retrieval_run (
    run_id            VARCHAR(64)  NOT NULL,
    status            VARCHAR(16)  NOT NULL,
    tie_break         VARCHAR(64),
    degraded_reason   VARCHAR(512),
    created_at        TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT pk_retrieval_run PRIMARY KEY (run_id),
    CONSTRAINT ck_retrieval_run_status CHECK (status IN ('COMPLETED', 'DEGRADED', 'FAILED'))
);

CREATE TABLE retrieval_selection (
    selection_id      BIGINT       NOT NULL AUTO_INCREMENT,
    run_id            VARCHAR(64)  NOT NULL,
    slot_id           VARCHAR(32)  NOT NULL,
    effective_weight  DECIMAL(6,3) NOT NULL,
    rank_position     INT          NOT NULL,
    created_at        TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT pk_retrieval_selection PRIMARY KEY (selection_id),
    CONSTRAINT fk_retrieval_selection_run FOREIGN KEY (run_id)
        REFERENCES retrieval_run (run_id) ON DELETE CASCADE,
    CONSTRAINT uq_retrieval_selection_run_slot UNIQUE (run_id, slot_id),
    CONSTRAINT ck_retrieval_selection_weight CHECK (effective_weight >= 0)
);

-- Weight-ordered retrieval by run id (AC: filter by run id returns selections in weight order).
CREATE INDEX ix_retrieval_selection_run_weight
    ON retrieval_selection (run_id, effective_weight DESC, slot_id);

-- Retention scan support: purge by age without full table scans.
CREATE INDEX ix_retrieval_run_created_at
    ON retrieval_run (created_at);
