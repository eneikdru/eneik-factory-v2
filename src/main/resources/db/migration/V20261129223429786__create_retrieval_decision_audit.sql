-- Retrieval decision audit: persist every selection with its effective weight
-- so later calibration and A/B comparison have real evidence.
-- Tables: retrieval_run (1) -> retrieval_selection (N), retrieval_slot_failure (N).

CREATE TABLE retrieval_run (
    id                BIGSERIAL    PRIMARY KEY,
    run_key           VARCHAR(64)  NOT NULL,
    query_hash        CHAR(64)     NOT NULL,
    tie_break         VARCHAR(32)  NOT NULL,
    status            VARCHAR(16)  NOT NULL DEFAULT 'COMPLETED',
    degraded          BOOLEAN      NOT NULL DEFAULT FALSE,
    created_at        TIMESTAMPTZ  NOT NULL DEFAULT now(),
    CONSTRAINT uq_retrieval_run_key UNIQUE (run_key),
    CONSTRAINT ck_retrieval_run_status
        CHECK (status IN ('COMPLETED', 'DEGRADED', 'FAILED')),
    CONSTRAINT ck_retrieval_run_tie_break
        CHECK (tie_break IN ('EFFECTIVE_WEIGHT_DESC', 'SLOT_ID_ASC', 'RECENCY_DESC')),
    CONSTRAINT ck_retrieval_run_degraded_consistency
        CHECK ((status = 'DEGRADED') = degraded)
);

CREATE INDEX ix_retrieval_run_created_at ON retrieval_run (created_at);

CREATE TABLE retrieval_selection (
    id                BIGSERIAL    PRIMARY KEY,
    run_id            BIGINT       NOT NULL,
    slot_id           VARCHAR(16)  NOT NULL,
    effective_weight  NUMERIC(8,4) NOT NULL,
    rank              INTEGER      NOT NULL,
    created_at        TIMESTAMPTZ  NOT NULL DEFAULT now(),
    CONSTRAINT fk_retrieval_selection_run
        FOREIGN KEY (run_id) REFERENCES retrieval_run (id) ON DELETE CASCADE,
    CONSTRAINT uq_retrieval_selection_run_slot UNIQUE (run_id, slot_id),
    CONSTRAINT ck_retrieval_selection_weight
        CHECK (effective_weight >= 0 AND effective_weight <= 8.0),
    CONSTRAINT ck_retrieval_selection_rank CHECK (rank >= 1)
);

CREATE INDEX ix_retrieval_selection_run_weight
    ON retrieval_selection (run_id, effective_weight DESC, slot_id ASC);

CREATE TABLE retrieval_slot_failure (
    id                BIGSERIAL    PRIMARY KEY,
    run_id            BIGINT       NOT NULL,
    slot_id           VARCHAR(16)  NOT NULL,
    reason            VARCHAR(255) NOT NULL,
    created_at        TIMESTAMPTZ  NOT NULL DEFAULT now(),
    CONSTRAINT fk_retrieval_slot_failure_run
        FOREIGN KEY (run_id) REFERENCES retrieval_run (id) ON DELETE CASCADE,
    CONSTRAINT uq_retrieval_slot_failure_run_slot UNIQUE (run_id, slot_id)
);

CREATE INDEX ix_retrieval_slot_failure_run ON retrieval_slot_failure (run_id);
