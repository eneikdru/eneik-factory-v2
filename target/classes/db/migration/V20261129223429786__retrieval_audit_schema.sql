-- Retrieval audit schema: persist retrieval decisions for audit and calibration.
-- Tables: retrieval_run (one row per retrieval run), retrieval_selection (one row per selected slot).
-- Retention: selections cascade-delete with their parent run so purging old runs
-- never leaves orphaned selections and never touches newer runs.

CREATE TABLE retrieval_run (
    id              BIGSERIAL    PRIMARY KEY,
    run_id          VARCHAR(64)  NOT NULL,
    status          VARCHAR(16)  NOT NULL,
    tie_break       VARCHAR(64),
    failed_slot_id  VARCHAR(64),
    created_at      TIMESTAMPTZ  NOT NULL DEFAULT now(),
    CONSTRAINT uq_retrieval_run_run_id UNIQUE (run_id),
    CONSTRAINT ck_retrieval_run_status CHECK (status IN ('OK', 'DEGRADED', 'FAILED'))
);

CREATE INDEX ix_retrieval_run_created_at ON retrieval_run (created_at);

CREATE TABLE retrieval_selection (
    id               BIGSERIAL    PRIMARY KEY,
    run_id           VARCHAR(64)  NOT NULL,
    slot_id          VARCHAR(64)  NOT NULL,
    effective_weight DOUBLE PRECISION NOT NULL,
    rank             INTEGER      NOT NULL,
    created_at       TIMESTAMPTZ  NOT NULL DEFAULT now(),
    CONSTRAINT fk_retrieval_selection_run
        FOREIGN KEY (run_id) REFERENCES retrieval_run (run_id)
        ON DELETE CASCADE,
    CONSTRAINT uq_retrieval_selection_run_slot UNIQUE (run_id, slot_id)
);

CREATE INDEX ix_retrieval_selection_run_weight
    ON retrieval_selection (run_id, effective_weight DESC, rank ASC);
