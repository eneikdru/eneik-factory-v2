-- Retrieval audit persistence: one run, many selections.
-- Retention purge deletes old runs; the FK cascade removes only their own
-- selections, so newer runs keep referential integrity.

CREATE TABLE retrieval_run (
    run_id        UUID         NOT NULL,
    query_text    VARCHAR(4096) NOT NULL,
    status        VARCHAR(16)  NOT NULL,
    failed_slot_id VARCHAR(64),
    created_at    TIMESTAMP WITH TIME ZONE NOT NULL,
    CONSTRAINT pk_retrieval_run PRIMARY KEY (run_id),
    CONSTRAINT ck_retrieval_run_status CHECK (status IN ('COMPLETED', 'DEGRADED', 'FAILED'))
);

CREATE INDEX idx_retrieval_run_created_at ON retrieval_run (created_at);

CREATE TABLE retrieval_selection (
    run_id           UUID        NOT NULL,
    slot_id          VARCHAR(64) NOT NULL,
    effective_weight DOUBLE PRECISION NOT NULL,
    tie_break        VARCHAR(64) NOT NULL,
    rank_position    INTEGER     NOT NULL,
    CONSTRAINT pk_retrieval_selection PRIMARY KEY (run_id, slot_id),
    CONSTRAINT fk_retrieval_selection_run
        FOREIGN KEY (run_id) REFERENCES retrieval_run (run_id) ON DELETE CASCADE
);

CREATE INDEX idx_retrieval_selection_run_weight
    ON retrieval_selection (run_id, effective_weight DESC, tie_break ASC);
