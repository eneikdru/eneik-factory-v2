-- Retrieval decision audit schema.
-- Persists every retrieval run together with the selections it made, their
-- effective weights and the tie-break that was applied, so that later weight
-- calibration and shadow A/B comparison have reproducible evidence.

CREATE TABLE retrieval_run (
    run_id          VARCHAR(64)  NOT NULL,
    query_text      TEXT         NOT NULL,
    status          VARCHAR(16)  NOT NULL,
    failed_slot_id  VARCHAR(32),
    created_at      TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT pk_retrieval_run PRIMARY KEY (run_id),
    CONSTRAINT ck_retrieval_run_status
        CHECK (status IN ('COMPLETED', 'DEGRADED')),
    CONSTRAINT ck_retrieval_run_failed_slot
        CHECK ((status = 'DEGRADED' AND failed_slot_id IS NOT NULL)
            OR (status = 'COMPLETED' AND failed_slot_id IS NULL))
);

CREATE INDEX ix_retrieval_run_created_at
    ON retrieval_run (created_at);

CREATE TABLE retrieval_selection (
    selection_id     BIGINT       NOT NULL,
    run_id           VARCHAR(64)  NOT NULL,
    slot_id          VARCHAR(32)  NOT NULL,
    effective_weight NUMERIC(6, 4) NOT NULL,
    tie_break        VARCHAR(64)  NOT NULL,
    rank_position    INTEGER      NOT NULL,
    created_at       TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT pk_retrieval_selection PRIMARY KEY (selection_id),
    CONSTRAINT fk_retrieval_selection_run
        FOREIGN KEY (run_id) REFERENCES retrieval_run (run_id)
        ON DELETE CASCADE,
    CONSTRAINT uq_retrieval_selection_run_slot UNIQUE (run_id, slot_id),
    CONSTRAINT ck_retrieval_selection_weight
        CHECK (effective_weight >= 0),
    CONSTRAINT ck_retrieval_selection_rank
        CHECK (rank_position >= 0)
);

CREATE INDEX ix_retrieval_selection_run_weight
    ON retrieval_selection (run_id, effective_weight DESC, rank_position ASC);
