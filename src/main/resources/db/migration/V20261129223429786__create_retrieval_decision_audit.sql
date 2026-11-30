-- Retrieval decision audit: one row per retrieval run, one row per selected slot.
-- Retention purges delete runs first via ON DELETE CASCADE, so newer runs never
-- lose referential integrity (no orphaned selections survive a purge).

CREATE TABLE retrieval_run (
    run_id            VARCHAR(64)  NOT NULL,
    query_hash        CHAR(64)     NOT NULL,
    status            VARCHAR(16)  NOT NULL,
    degraded_reason   VARCHAR(255),
    created_at        TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT pk_retrieval_run PRIMARY KEY (run_id),
    CONSTRAINT ck_retrieval_run_status
        CHECK (status IN ('COMPLETED', 'DEGRADED', 'FAILED'))
);

CREATE TABLE retrieval_selection (
    selection_id      BIGINT       NOT NULL AUTO_INCREMENT,
    run_id            VARCHAR(64)  NOT NULL,
    slot_id           VARCHAR(32)  NOT NULL,
    effective_weight  DOUBLE       NOT NULL,
    tie_break         VARCHAR(64)  NOT NULL,
    failed            BOOLEAN      NOT NULL DEFAULT FALSE,
    failure_reason    VARCHAR(255),
    created_at        TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT pk_retrieval_selection PRIMARY KEY (selection_id),
    CONSTRAINT fk_retrieval_selection_run
        FOREIGN KEY (run_id) REFERENCES retrieval_run (run_id)
        ON DELETE CASCADE,
    CONSTRAINT uq_retrieval_selection_run_slot UNIQUE (run_id, slot_id),
    CONSTRAINT ck_retrieval_selection_weight
        CHECK (effective_weight >= 0.0),
    CONSTRAINT ck_retrieval_selection_failed_reason
        CHECK (failed = FALSE OR failure_reason IS NOT NULL)
);

-- Serves "all selections for a run, in weight order" without a sort step.
CREATE INDEX ix_retrieval_selection_run_weight
    ON retrieval_selection (run_id, effective_weight DESC, selection_id ASC);

-- Serves retention scans by age.
CREATE INDEX ix_retrieval_run_created_at
    ON retrieval_run (created_at);
