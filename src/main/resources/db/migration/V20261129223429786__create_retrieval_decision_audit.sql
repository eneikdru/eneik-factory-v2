-- Retrieval decision audit: one row per retrieval run, one row per selected slot.
-- Version reserved by the orchestrator; do not renumber.

CREATE TABLE retrieval_run (
    id              BIGSERIAL    PRIMARY KEY,
    run_key         VARCHAR(64)  NOT NULL,
    query_text      TEXT         NOT NULL,
    status          VARCHAR(16)  NOT NULL,
    failed_slot_id  VARCHAR(32),
    tie_break       VARCHAR(64)  NOT NULL,
    created_at      TIMESTAMPTZ  NOT NULL DEFAULT now(),
    CONSTRAINT uq_retrieval_run_key UNIQUE (run_key),
    CONSTRAINT ck_retrieval_run_status
        CHECK (status IN ('COMPLETED', 'DEGRADED', 'FAILED')),
    CONSTRAINT ck_retrieval_run_degraded_has_slot
        CHECK (status <> 'DEGRADED' OR failed_slot_id IS NOT NULL)
);

CREATE TABLE retrieval_selection (
    id                BIGSERIAL     PRIMARY KEY,
    run_id            BIGINT        NOT NULL,
    slot_id           VARCHAR(32)   NOT NULL,
    effective_weight  NUMERIC(10,4) NOT NULL,
    rank_position     INTEGER       NOT NULL,
    created_at        TIMESTAMPTZ   NOT NULL DEFAULT now(),
    CONSTRAINT fk_retrieval_selection_run
        FOREIGN KEY (run_id) REFERENCES retrieval_run (id) ON DELETE CASCADE,
    CONSTRAINT uq_retrieval_selection_run_slot UNIQUE (run_id, slot_id),
    CONSTRAINT ck_retrieval_selection_weight_non_negative
        CHECK (effective_weight >= 0),
    CONSTRAINT ck_retrieval_selection_rank_positive
        CHECK (rank_position > 0)
);

-- Serves 'filter by run id, return selections in weight order' directly from storage.
CREATE INDEX ix_retrieval_selection_run_weight
    ON retrieval_selection (run_id, effective_weight DESC, slot_id ASC);

-- Serves retention sweeps over run age.
CREATE INDEX ix_retrieval_run_created_at
    ON retrieval_run (created_at);
