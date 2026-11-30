-- Retrieval decision audit: one row per retrieval run, one row per selected slot.
-- Reserved orchestrator version; single migration for this slice.

CREATE TABLE retrieval_run (
    run_id            VARCHAR(64)  NOT NULL,
    query_hash        CHAR(64)     NOT NULL,
    tie_break         VARCHAR(32)  NOT NULL,
    status            VARCHAR(16)  NOT NULL,
    failed_slot_id    VARCHAR(32)  NULL,
    created_at        TIMESTAMPTZ  NOT NULL DEFAULT now(),
    CONSTRAINT pk_retrieval_run PRIMARY KEY (run_id),
    CONSTRAINT ck_retrieval_run_status
        CHECK (status IN ('COMPLETE', 'DEGRADED')),
    CONSTRAINT ck_retrieval_run_tie_break
        CHECK (tie_break IN ('EFFECTIVE_WEIGHT_DESC', 'SLOT_ID_ASC', 'RECENCY_DESC')),
    CONSTRAINT ck_retrieval_run_degraded_has_failed_slot
        CHECK ((status = 'DEGRADED') = (failed_slot_id IS NOT NULL))
);

CREATE TABLE retrieval_selection (
    run_id            VARCHAR(64)  NOT NULL,
    slot_id           VARCHAR(32)  NOT NULL,
    effective_weight  DOUBLE PRECISION NOT NULL,
    rank              INTEGER      NOT NULL,
    CONSTRAINT pk_retrieval_selection PRIMARY KEY (run_id, slot_id),
    CONSTRAINT fk_retrieval_selection_run
        FOREIGN KEY (run_id) REFERENCES retrieval_run (run_id) ON DELETE CASCADE,
    CONSTRAINT ck_retrieval_selection_weight_finite
        CHECK (effective_weight = effective_weight AND effective_weight <> 'Infinity'::double precision AND effective_weight <> '-Infinity'::double precision),
    CONSTRAINT ck_retrieval_selection_rank_positive
        CHECK (rank >= 1),
    CONSTRAINT uq_retrieval_selection_run_rank UNIQUE (run_id, rank)
);

CREATE INDEX ix_retrieval_selection_run_weight
    ON retrieval_selection (run_id, effective_weight DESC, slot_id ASC);

CREATE INDEX ix_retrieval_run_created_at
    ON retrieval_run (created_at);
