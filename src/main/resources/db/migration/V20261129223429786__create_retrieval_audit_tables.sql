-- Retrieval decision audit schema.
-- Stores, for every retrieval run, the selected slot ids, their effective weights
-- and the tie-break applied, so later calibration and A/B comparison have evidence.

CREATE TABLE retrieval_run (
    id              BIGSERIAL    PRIMARY KEY,
    run_key         VARCHAR(128) NOT NULL,
    status          VARCHAR(16)  NOT NULL,
    failed_slot_id  VARCHAR(64),
    created_at      TIMESTAMPTZ  NOT NULL DEFAULT now(),
    CONSTRAINT uq_retrieval_run_run_key UNIQUE (run_key),
    CONSTRAINT ck_retrieval_run_status
        CHECK (status IN ('COMPLETED', 'DEGRADED')),
    CONSTRAINT ck_retrieval_run_degraded_has_failed_slot
        CHECK ((status = 'DEGRADED') = (failed_slot_id IS NOT NULL))
);

CREATE TABLE retrieval_selection (
    id                BIGSERIAL      PRIMARY KEY,
    run_id            BIGINT         NOT NULL,
    slot_id           VARCHAR(64)    NOT NULL,
    effective_weight  NUMERIC(10, 4) NOT NULL,
    tie_break         VARCHAR(64)    NOT NULL,
    selection_rank    INTEGER        NOT NULL,
    created_at        TIMESTAMPTZ    NOT NULL DEFAULT now(),
    CONSTRAINT fk_retrieval_selection_run
        FOREIGN KEY (run_id) REFERENCES retrieval_run (id) ON DELETE CASCADE,
    CONSTRAINT uq_retrieval_selection_run_slot UNIQUE (run_id, slot_id),
    CONSTRAINT ck_retrieval_selection_rank_positive CHECK (selection_rank > 0)
);

CREATE INDEX idx_retrieval_selection_run_weight
    ON retrieval_selection (run_id, effective_weight DESC, selection_rank ASC);

CREATE INDEX idx_retrieval_run_created_at
    ON retrieval_run (created_at);
