-- Retrieval audit schema: one header row per retrieval run, one row per selected slot.
-- Weights are stored as NUMERIC so calibration can compare them without float drift.

CREATE TABLE IF NOT EXISTS retrieval_run (
    run_id          VARCHAR(64)  PRIMARY KEY,
    query_text      TEXT         NOT NULL,
    status          VARCHAR(16)  NOT NULL,
    degraded_reason VARCHAR(255),
    created_at      TIMESTAMPTZ  NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT ck_retrieval_run_status
        CHECK (status IN ('COMPLETED', 'DEGRADED', 'FAILED'))
);

CREATE TABLE IF NOT EXISTS retrieval_selection (
    selection_id     BIGSERIAL    PRIMARY KEY,
    run_id           VARCHAR(64)  NOT NULL,
    slot_id          VARCHAR(32)  NOT NULL,
    entity_id        VARCHAR(32)  NOT NULL,
    effective_weight NUMERIC(6,3) NOT NULL,
    tier             VARCHAR(8)   NOT NULL,
    tie_break        VARCHAR(64)  NOT NULL,
    rank_position    INTEGER      NOT NULL,
    failed           BOOLEAN      NOT NULL DEFAULT FALSE,
    created_at       TIMESTAMPTZ  NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT fk_retrieval_selection_run
        FOREIGN KEY (run_id) REFERENCES retrieval_run (run_id) ON DELETE CASCADE,
    CONSTRAINT ck_retrieval_selection_weight
        CHECK (effective_weight >= 0),
    CONSTRAINT ck_retrieval_selection_rank
        CHECK (rank_position >= 0),
    CONSTRAINT uq_retrieval_selection_run_slot
        UNIQUE (run_id, slot_id)
);

-- Serves the "all selections for a run, in weight order" read path.
CREATE INDEX IF NOT EXISTS ix_retrieval_selection_run_weight
    ON retrieval_selection (run_id, effective_weight DESC, rank_position ASC);

-- Serves retention sweeps by age.
CREATE INDEX IF NOT EXISTS ix_retrieval_run_created_at
    ON retrieval_run (created_at);
