-- Retrieval audit schema: persists every retrieval decision (selected slot ids,
-- effective weights, tie-break applied) plus failed slot loads so a run can be
-- marked degraded instead of failed.
--
-- Normalized to 3NF: run header (retrieval_run), selection facts
-- (retrieval_selection), failure facts (retrieval_run_slot_failure).
-- Referential integrity: selections and failures cascade with their run, so a
-- retention purge of old runs can never orphan rows of newer runs.

CREATE TABLE retrieval_run (
    run_id            VARCHAR(64)  NOT NULL,
    query_text        TEXT         NOT NULL,
    status            VARCHAR(16)  NOT NULL,
    degraded          BOOLEAN      NOT NULL DEFAULT FALSE,
    created_at        TIMESTAMP    NOT NULL,
    CONSTRAINT pk_retrieval_run PRIMARY KEY (run_id),
    CONSTRAINT ck_retrieval_run_status
        CHECK (status IN ('COMPLETED', 'DEGRADED', 'FAILED'))
);

CREATE INDEX ix_retrieval_run_created_at
    ON retrieval_run (created_at);

CREATE TABLE retrieval_selection (
    selection_id      BIGINT       NOT NULL AUTO_INCREMENT,
    run_id            VARCHAR(64)  NOT NULL,
    slot_id           VARCHAR(32)  NOT NULL,
    effective_weight  DECIMAL(10, 4) NOT NULL,
    tie_break         VARCHAR(64)  NOT NULL,
    rank_position     INTEGER      NOT NULL,
    CONSTRAINT pk_retrieval_selection PRIMARY KEY (selection_id),
    CONSTRAINT fk_retrieval_selection_run
        FOREIGN KEY (run_id) REFERENCES retrieval_run (run_id)
        ON DELETE CASCADE,
    CONSTRAINT uq_retrieval_selection_run_slot
        UNIQUE (run_id, slot_id),
    CONSTRAINT ck_retrieval_selection_weight
        CHECK (effective_weight >= 0),
    CONSTRAINT ck_retrieval_selection_rank
        CHECK (rank_position >= 0)
);

CREATE INDEX ix_retrieval_selection_run_weight
    ON retrieval_selection (run_id, effective_weight DESC, rank_position ASC);

CREATE TABLE retrieval_run_slot_failure (
    failure_id        BIGINT       NOT NULL AUTO_INCREMENT,
    run_id            VARCHAR(64)  NOT NULL,
    slot_id           VARCHAR(32)  NOT NULL,
    reason            VARCHAR(255) NOT NULL,
    occurred_at       TIMESTAMP    NOT NULL,
    CONSTRAINT pk_retrieval_run_slot_failure PRIMARY KEY (failure_id),
    CONSTRAINT fk_retrieval_run_slot_failure_run
        FOREIGN KEY (run_id) REFERENCES retrieval_run (run_id)
        ON DELETE CASCADE
);

CREATE INDEX ix_retrieval_run_slot_failure_run
    ON retrieval_run_slot_failure (run_id);
