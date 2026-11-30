-- Retrieval decision audit schema (BARCAN-TAG-08).
-- Stores one row per retrieval run and one row per selected slot, so later
-- calibration and A/B comparison have real evidence to work from.

CREATE TABLE retrieval_run (
    run_id          VARCHAR(64)  NOT NULL,
    query_text      TEXT         NOT NULL,
    status          VARCHAR(16)  NOT NULL,
    degraded        BOOLEAN      NOT NULL DEFAULT FALSE,
    failed_slot_id  VARCHAR(64),
    tie_break       VARCHAR(64),
    started_at      TIMESTAMP WITH TIME ZONE NOT NULL,
    completed_at    TIMESTAMP WITH TIME ZONE,
    CONSTRAINT pk_retrieval_run PRIMARY KEY (run_id),
    CONSTRAINT ck_retrieval_run_status
        CHECK (status IN ('RUNNING', 'COMPLETED', 'DEGRADED')),
    CONSTRAINT ck_retrieval_run_degraded_consistency
        CHECK ((status = 'DEGRADED') = degraded),
    CONSTRAINT ck_retrieval_run_failed_slot
        CHECK (degraded = FALSE OR failed_slot_id IS NOT NULL)
);

CREATE TABLE retrieval_selection (
    selection_id     BIGINT       NOT NULL,
    run_id           VARCHAR(64)  NOT NULL,
    slot_id          VARCHAR(64)  NOT NULL,
    effective_weight DOUBLE PRECISION NOT NULL,
    rank_position    INTEGER      NOT NULL,
    tie_break        VARCHAR(64),
    created_at       TIMESTAMP WITH TIME ZONE NOT NULL,
    CONSTRAINT pk_retrieval_selection PRIMARY KEY (selection_id),
    CONSTRAINT fk_retrieval_selection_run
        FOREIGN KEY (run_id) REFERENCES retrieval_run (run_id)
        ON DELETE CASCADE,
    CONSTRAINT uq_retrieval_selection_run_slot UNIQUE (run_id, slot_id),
    CONSTRAINT ck_retrieval_selection_weight
        CHECK (effective_weight >= 0.0 AND effective_weight <= 8.0),
    CONSTRAINT ck_retrieval_selection_rank
        CHECK (rank_position >= 1)
);

CREATE INDEX ix_retrieval_selection_run_weight
    ON retrieval_selection (run_id, effective_weight DESC, rank_position ASC);

CREATE INDEX ix_retrieval_run_started_at
    ON retrieval_run (started_at);
