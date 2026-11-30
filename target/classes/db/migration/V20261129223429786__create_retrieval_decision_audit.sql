-- Retrieval decision audit schema (BARCAN-TAG-08)
-- Stores, per retrieval run, the selected slots with their effective weights,
-- the tie-break applied, and degraded-run markers for failed slot loads.

CREATE TABLE retrieval_run (
    run_id            VARCHAR(64)  NOT NULL,
    query_hash        VARCHAR(64)  NOT NULL,
    started_at        TIMESTAMPTZ  NOT NULL,
    completed_at      TIMESTAMPTZ  NULL,
    status            VARCHAR(16)  NOT NULL,
    degraded          BOOLEAN      NOT NULL DEFAULT FALSE,
    failed_slot_id    VARCHAR(32)  NULL,
    tie_break         VARCHAR(32)  NULL,
    CONSTRAINT pk_retrieval_run PRIMARY KEY (run_id),
    CONSTRAINT ck_retrieval_run_status
        CHECK (status IN ('RUNNING', 'COMPLETED', 'DEGRADED', 'FAILED')),
    CONSTRAINT ck_retrieval_run_degraded_consistency
        CHECK ((degraded = FALSE AND failed_slot_id IS NULL)
            OR (degraded = TRUE  AND failed_slot_id IS NOT NULL)),
    CONSTRAINT ck_retrieval_run_completed_after_started
        CHECK (completed_at IS NULL OR completed_at >= started_at)
);

CREATE TABLE retrieval_selection (
    selection_id      BIGSERIAL    NOT NULL,
    run_id            VARCHAR(64)  NOT NULL,
    slot_id           VARCHAR(32)  NOT NULL,
    rank_position     INTEGER      NOT NULL,
    effective_weight  NUMERIC(10, 4) NOT NULL,
    tier              VARCHAR(8)   NOT NULL,
    created_at        TIMESTAMPTZ  NOT NULL DEFAULT now(),
    CONSTRAINT pk_retrieval_selection PRIMARY KEY (selection_id),
    CONSTRAINT fk_retrieval_selection_run
        FOREIGN KEY (run_id) REFERENCES retrieval_run (run_id) ON DELETE CASCADE,
    CONSTRAINT uq_retrieval_selection_run_slot UNIQUE (run_id, slot_id),
    CONSTRAINT ck_retrieval_selection_rank_positive CHECK (rank_position > 0),
    CONSTRAINT ck_retrieval_selection_weight_non_negative CHECK (effective_weight >= 0),
    CONSTRAINT ck_retrieval_selection_tier
        CHECK (tier IN ('T1', 'T2', 'T3'))
);

-- Serves the "all selections for a run, in weight order" read path.
CREATE INDEX ix_retrieval_selection_run_weight
    ON retrieval_selection (run_id, effective_weight DESC, rank_position ASC);

-- Serves retention sweeps by age without a full scan.
CREATE INDEX ix_retrieval_run_started_at
    ON retrieval_run (started_at);
