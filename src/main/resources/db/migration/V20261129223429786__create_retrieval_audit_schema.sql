-- Retrieval audit schema: persist every retrieval decision (selected slots,
-- effective weights, tie-break applied) plus degraded-run evidence.
-- Version reserved by the orchestrator; do not renumber.

CREATE TABLE retrieval_run (
    run_id            VARCHAR(64)  NOT NULL,
    query_fingerprint VARCHAR(128) NOT NULL,
    tie_break         VARCHAR(64)  NOT NULL,
    status            VARCHAR(16)  NOT NULL,
    degraded_reason   VARCHAR(256),
    created_at        TIMESTAMP    NOT NULL,
    CONSTRAINT pk_retrieval_run PRIMARY KEY (run_id),
    CONSTRAINT ck_retrieval_run_status
        CHECK (status IN ('RUNNING', 'COMPLETED', 'DEGRADED')),
    CONSTRAINT ck_retrieval_run_degraded_reason
        CHECK ((status = 'DEGRADED') = (degraded_reason IS NOT NULL))
);

CREATE TABLE retrieval_selection (
    selection_id      BIGINT       NOT NULL AUTO_INCREMENT,
    run_id            VARCHAR(64)  NOT NULL,
    slot_id           VARCHAR(32)  NOT NULL,
    effective_weight  DECIMAL(6,3) NOT NULL,
    rank_position     INTEGER      NOT NULL,
    failed            BOOLEAN      NOT NULL DEFAULT FALSE,
    failure_reason    VARCHAR(256),
    created_at        TIMESTAMP    NOT NULL,
    CONSTRAINT pk_retrieval_selection PRIMARY KEY (selection_id),
    CONSTRAINT fk_retrieval_selection_run
        FOREIGN KEY (run_id) REFERENCES retrieval_run (run_id) ON DELETE CASCADE,
    CONSTRAINT uq_retrieval_selection_run_slot UNIQUE (run_id, slot_id),
    CONSTRAINT ck_retrieval_selection_weight
        CHECK (effective_weight >= 0.000 AND effective_weight <= 8.000),
    CONSTRAINT ck_retrieval_selection_rank
        CHECK (rank_position >= 0),
    CONSTRAINT ck_retrieval_selection_failure
        CHECK ((failed = TRUE) = (failure_reason IS NOT NULL))
);

-- Weight-ordered retrieval for a single run (Acceptance: filter by run id,
-- returned in weight order).
CREATE INDEX ix_retrieval_selection_run_weight
    ON retrieval_selection (run_id, effective_weight DESC, rank_position ASC);

-- Retention sweep support: find runs older than the window cheaply.
CREATE INDEX ix_retrieval_run_created_at
    ON retrieval_run (created_at);
