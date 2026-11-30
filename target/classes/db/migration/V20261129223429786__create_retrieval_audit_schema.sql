-- Retrieval audit schema: persist retrieval decisions for calibration and A/B comparison.
-- Tables: retrieval_run (one row per run), retrieval_selection (one row per selected slot).

CREATE TABLE retrieval_run (
    id              BIGSERIAL    PRIMARY KEY,
    run_id          VARCHAR(64)  NOT NULL,
    status          VARCHAR(16)  NOT NULL DEFAULT 'COMPLETED',
    failed_slot_id  VARCHAR(64),
    tie_break       VARCHAR(64),
    created_at      TIMESTAMPTZ  NOT NULL DEFAULT now(),
    CONSTRAINT uq_retrieval_run_run_id UNIQUE (run_id),
    CONSTRAINT ck_retrieval_run_status
        CHECK (status IN ('COMPLETED', 'DEGRADED', 'FAILED'))
);

CREATE INDEX ix_retrieval_run_created_at
    ON retrieval_run (created_at);

CREATE TABLE retrieval_selection (
    id               BIGSERIAL     PRIMARY KEY,
    run_id           VARCHAR(64)   NOT NULL,
    slot_id          VARCHAR(64)   NOT NULL,
    effective_weight DOUBLE PRECISION NOT NULL,
    rank             INTEGER       NOT NULL,
    created_at       TIMESTAMPTZ   NOT NULL DEFAULT now(),
    CONSTRAINT fk_retrieval_selection_run
        FOREIGN KEY (run_id) REFERENCES retrieval_run (run_id)
        ON DELETE CASCADE,
    CONSTRAINT uq_retrieval_selection_run_slot UNIQUE (run_id, slot_id),
    CONSTRAINT ck_retrieval_selection_weight CHECK (effective_weight >= 0)
);

CREATE INDEX ix_retrieval_selection_run_weight
    ON retrieval_selection (run_id, effective_weight DESC, rank ASC);
