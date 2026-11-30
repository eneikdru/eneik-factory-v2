-- Retrieval audit schema: one row per retrieval run, one row per selected slot.
-- Version reserved by the orchestrator; do not renumber.

CREATE TABLE retrieval_run (
    run_id          VARCHAR(64)  NOT NULL,
    query_text      TEXT         NOT NULL,
    status          VARCHAR(16)  NOT NULL,
    failed_slot_id  VARCHAR(32),
    started_at      TIMESTAMP WITH TIME ZONE NOT NULL,
    completed_at    TIMESTAMP WITH TIME ZONE,
    CONSTRAINT pk_retrieval_run PRIMARY KEY (run_id),
    CONSTRAINT ck_retrieval_run_status
        CHECK (status IN ('COMPLETED', 'DEGRADED')),
    CONSTRAINT ck_retrieval_run_degraded_slot
        CHECK ((status = 'DEGRADED' AND failed_slot_id IS NOT NULL)
            OR (status = 'COMPLETED' AND failed_slot_id IS NULL))
);

CREATE TABLE retrieval_selection (
    selection_id      BIGINT       NOT NULL AUTO_INCREMENT,
    run_id            VARCHAR(64)  NOT NULL,
    slot_id           VARCHAR(32)  NOT NULL,
    entity_id         VARCHAR(32)  NOT NULL,
    tier              VARCHAR(8)   NOT NULL,
    base_weight       DECIMAL(6,3) NOT NULL,
    effective_weight  DECIMAL(6,3) NOT NULL,
    tie_break         VARCHAR(64)  NOT NULL,
    rank_position     INTEGER      NOT NULL,
    CONSTRAINT pk_retrieval_selection PRIMARY KEY (selection_id),
    CONSTRAINT fk_retrieval_selection_run
        FOREIGN KEY (run_id) REFERENCES retrieval_run (run_id)
        ON DELETE CASCADE,
    CONSTRAINT uq_retrieval_selection_run_slot UNIQUE (run_id, slot_id),
    CONSTRAINT ck_retrieval_selection_tier
        CHECK (tier IN ('T1', 'T2', 'T3')),
    CONSTRAINT ck_retrieval_selection_weights
        CHECK (base_weight >= 0 AND effective_weight >= 0),
    CONSTRAINT ck_retrieval_selection_rank
        CHECK (rank_position >= 1)
);

CREATE INDEX ix_retrieval_selection_run_weight
    ON retrieval_selection (run_id, effective_weight DESC, slot_id);

CREATE INDEX ix_retrieval_run_started_at
    ON retrieval_run (started_at);
