-- Retrieval decision audit schema (BARCAN-TAG-08)
-- Stores every retrieval run together with the selections it made, so that
-- later calibration and A/B comparison have real evidence to work from.

CREATE TABLE retrieval_run (
    run_id            VARCHAR(64)  NOT NULL,
    query_hash        VARCHAR(64)  NOT NULL,
    status            VARCHAR(16)  NOT NULL DEFAULT 'COMPLETED',
    degraded          BOOLEAN      NOT NULL DEFAULT FALSE,
    failed_slot_id    VARCHAR(32),
    created_at        TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT pk_retrieval_run PRIMARY KEY (run_id),
    CONSTRAINT ck_retrieval_run_status
        CHECK (status IN ('COMPLETED', 'DEGRADED', 'FAILED')),
    CONSTRAINT ck_retrieval_run_degraded_consistency
        CHECK ((degraded = FALSE AND failed_slot_id IS NULL)
            OR (degraded = TRUE  AND failed_slot_id IS NOT NULL))
);

CREATE INDEX ix_retrieval_run_created_at ON retrieval_run (created_at);
CREATE INDEX ix_retrieval_run_status ON retrieval_run (status);

CREATE TABLE retrieval_selection (
    selection_id      BIGINT       NOT NULL AUTO_INCREMENT,
    run_id            VARCHAR(64)  NOT NULL,
    slot_id           VARCHAR(32)  NOT NULL,
    effective_weight  NUMERIC(10, 4) NOT NULL,
    tie_break         VARCHAR(64)  NOT NULL,
    rank_position     INTEGER      NOT NULL,
    created_at        TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT pk_retrieval_selection PRIMARY KEY (selection_id),
    CONSTRAINT fk_retrieval_selection_run
        FOREIGN KEY (run_id) REFERENCES retrieval_run (run_id)
        ON DELETE CASCADE,
    CONSTRAINT uq_retrieval_selection_run_slot UNIQUE (run_id, slot_id),
    CONSTRAINT ck_retrieval_selection_weight_non_negative
        CHECK (effective_weight >= 0),
    CONSTRAINT ck_retrieval_selection_rank_positive
        CHECK (rank_position >= 1)
);

CREATE INDEX ix_retrieval_selection_run_weight
    ON retrieval_selection (run_id, effective_weight DESC, rank_position ASC);
