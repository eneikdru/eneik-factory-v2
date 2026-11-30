-- Retrieval decision audit: persist every selection with its weights so later
-- calibration and A/B comparison have real evidence to work from.
-- Single migration, orchestrator-reserved version V20261129223429786.

CREATE TABLE retrieval_run (
    run_id            VARCHAR(64)  NOT NULL,
    query_hash        CHAR(64)     NOT NULL,
    status            VARCHAR(16)  NOT NULL,
    tie_break         VARCHAR(64)  NOT NULL,
    memory_k          INTEGER      NOT NULL,
    created_at        TIMESTAMP    NOT NULL,
    CONSTRAINT pk_retrieval_run PRIMARY KEY (run_id),
    CONSTRAINT ck_retrieval_run_status
        CHECK (status IN ('COMPLETED', 'DEGRADED')),
    CONSTRAINT ck_retrieval_run_memory_k CHECK (memory_k > 0)
);

CREATE INDEX ix_retrieval_run_created_at ON retrieval_run (created_at);

CREATE TABLE retrieval_selection (
    selection_id      BIGINT       NOT NULL AUTO_INCREMENT,
    run_id            VARCHAR(64)  NOT NULL,
    slot_id           VARCHAR(32)  NOT NULL,
    rank_position     INTEGER      NOT NULL,
    effective_weight  DECIMAL(6,4) NOT NULL,
    base_weight       DECIMAL(6,4) NOT NULL,
    tier              VARCHAR(8)   NOT NULL,
    CONSTRAINT pk_retrieval_selection PRIMARY KEY (selection_id),
    CONSTRAINT uq_retrieval_selection_run_slot UNIQUE (run_id, slot_id),
    CONSTRAINT fk_retrieval_selection_run
        FOREIGN KEY (run_id) REFERENCES retrieval_run (run_id) ON DELETE CASCADE,
    CONSTRAINT ck_retrieval_selection_rank CHECK (rank_position >= 0),
    CONSTRAINT ck_retrieval_selection_weight CHECK (effective_weight >= 0 AND base_weight >= 0),
    CONSTRAINT ck_retrieval_selection_tier CHECK (tier IN ('T1', 'T2', 'T3'))
);

CREATE INDEX ix_retrieval_selection_run_weight
    ON retrieval_selection (run_id, effective_weight DESC, rank_position ASC);

CREATE TABLE retrieval_failed_slot (
    failure_id        BIGINT       NOT NULL AUTO_INCREMENT,
    run_id            VARCHAR(64)  NOT NULL,
    slot_id           VARCHAR(32)  NOT NULL,
    reason_code       VARCHAR(64)  NOT NULL,
    CONSTRAINT pk_retrieval_failed_slot PRIMARY KEY (failure_id),
    CONSTRAINT uq_retrieval_failed_slot_run_slot UNIQUE (run_id, slot_id),
    CONSTRAINT fk_retrieval_failed_slot_run
        FOREIGN KEY (run_id) REFERENCES retrieval_run (run_id) ON DELETE CASCADE
);

CREATE INDEX ix_retrieval_failed_slot_run ON retrieval_failed_slot (run_id);
