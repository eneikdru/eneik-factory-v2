-- Retrieval decision audit: persists every selection made during a retrieval run
-- together with its effective weight and the tie-break that resolved ordering.
-- Version reserved by the orchestrator; do not renumber.

CREATE TABLE retrieval_run (
    id              BIGSERIAL    PRIMARY KEY,
    run_key         VARCHAR(128) NOT NULL,
    status          VARCHAR(16)  NOT NULL DEFAULT 'COMPLETED',
    failed_slot_id  VARCHAR(32),
    created_at      TIMESTAMPTZ  NOT NULL DEFAULT now(),
    CONSTRAINT uq_retrieval_run_key UNIQUE (run_key),
    CONSTRAINT ck_retrieval_run_status
        CHECK (status IN ('COMPLETED', 'DEGRADED')),
    CONSTRAINT ck_retrieval_run_degraded_evidence
        CHECK ((status = 'DEGRADED') = (failed_slot_id IS NOT NULL))
);

CREATE TABLE retrieval_selection (
    id               BIGSERIAL      PRIMARY KEY,
    run_id           BIGINT         NOT NULL,
    slot_id          VARCHAR(32)    NOT NULL,
    effective_weight NUMERIC(10, 4) NOT NULL,
    tie_break        VARCHAR(64)    NOT NULL,
    rank_position    INTEGER        NOT NULL,
    created_at       TIMESTAMPTZ    NOT NULL DEFAULT now(),
    CONSTRAINT fk_retrieval_selection_run
        FOREIGN KEY (run_id) REFERENCES retrieval_run (id) ON DELETE CASCADE,
    CONSTRAINT uq_retrieval_selection_run_slot UNIQUE (run_id, slot_id),
    CONSTRAINT ck_retrieval_selection_weight_non_negative
        CHECK (effective_weight >= 0),
    CONSTRAINT ck_retrieval_selection_rank_positive
        CHECK (rank_position > 0)
);

-- Serves the acceptance criterion: filter by run id, return selections in weight order.
CREATE INDEX ix_retrieval_selection_run_weight
    ON retrieval_selection (run_id, effective_weight DESC, rank_position ASC);

-- Serves retention sweeps by age.
CREATE INDEX ix_retrieval_run_created_at
    ON retrieval_run (created_at);
