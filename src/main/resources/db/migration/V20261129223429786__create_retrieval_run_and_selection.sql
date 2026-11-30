-- Persist retrieval decisions for audit and calibration.
-- Parent: one row per retrieval run. Child: one row per selected slot.

CREATE TABLE retrieval_run (
    id                BIGSERIAL    PRIMARY KEY,
    run_id            VARCHAR(64)  NOT NULL,
    query_text        TEXT         NOT NULL,
    degraded          BOOLEAN      NOT NULL DEFAULT FALSE,
    failed_slot_id    VARCHAR(32),
    created_at        TIMESTAMPTZ  NOT NULL DEFAULT now(),
    CONSTRAINT uq_retrieval_run_run_id UNIQUE (run_id),
    CONSTRAINT ck_retrieval_run_degraded_failed_slot
        CHECK (degraded = FALSE OR failed_slot_id IS NOT NULL)
);

CREATE INDEX ix_retrieval_run_created_at
    ON retrieval_run (created_at);

CREATE TABLE retrieval_selection (
    id                BIGSERIAL    PRIMARY KEY,
    retrieval_run_id  BIGINT       NOT NULL,
    slot_id           VARCHAR(32)  NOT NULL,
    effective_weight  NUMERIC(10, 4) NOT NULL,
    rank_position     INTEGER      NOT NULL,
    tie_break         VARCHAR(64)  NOT NULL,
    created_at        TIMESTAMPTZ  NOT NULL DEFAULT now(),
    CONSTRAINT fk_retrieval_selection_run
        FOREIGN KEY (retrieval_run_id) REFERENCES retrieval_run (id) ON DELETE CASCADE,
    CONSTRAINT uq_retrieval_selection_run_slot
        UNIQUE (retrieval_run_id, slot_id),
    CONSTRAINT ck_retrieval_selection_rank_positive
        CHECK (rank_position > 0)
);

CREATE INDEX ix_retrieval_selection_run_weight
    ON retrieval_selection (retrieval_run_id, effective_weight DESC, rank_position ASC);
