-- Retrieval audit persistence: one row per retrieval run, one row per selected slot.
-- Version reserved by the orchestrator; do not renumber.

CREATE TABLE retrieval_run (
    run_id            VARCHAR(64)  NOT NULL,
    query_fingerprint VARCHAR(128) NOT NULL,
    status            VARCHAR(16)  NOT NULL,
    degraded_reason   VARCHAR(512),
    created_at        TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT pk_retrieval_run PRIMARY KEY (run_id),
    CONSTRAINT ck_retrieval_run_status CHECK (status IN ('COMPLETED', 'DEGRADED')),
    CONSTRAINT ck_retrieval_run_degraded CHECK (
        (status = 'COMPLETED' AND degraded_reason IS NULL)
        OR (status = 'DEGRADED' AND degraded_reason IS NOT NULL)
    )
);

CREATE INDEX ix_retrieval_run_created_at ON retrieval_run (created_at);

CREATE TABLE retrieval_selection (
    selection_id     BIGINT       NOT NULL AUTO_INCREMENT,
    run_id           VARCHAR(64)  NOT NULL,
    slot_id          VARCHAR(32)  NOT NULL,
    effective_weight NUMERIC(6,3) NOT NULL,
    tie_break        VARCHAR(64)  NOT NULL,
    selection_rank   INTEGER      NOT NULL,
    CONSTRAINT pk_retrieval_selection PRIMARY KEY (selection_id),
    CONSTRAINT fk_retrieval_selection_run FOREIGN KEY (run_id)
        REFERENCES retrieval_run (run_id) ON DELETE CASCADE,
    CONSTRAINT uq_retrieval_selection_run_slot UNIQUE (run_id, slot_id),
    CONSTRAINT ck_retrieval_selection_weight CHECK (effective_weight >= 0),
    CONSTRAINT ck_retrieval_selection_rank CHECK (selection_rank >= 0)
);

CREATE INDEX ix_retrieval_selection_run_weight
    ON retrieval_selection (run_id, effective_weight DESC, selection_rank ASC);

-- Failed slot loads are recorded as selections with a null weight marker row in the
-- degraded-slot table, so a degraded run keeps its successful selections intact.
CREATE TABLE retrieval_failed_slot (
    run_id      VARCHAR(64) NOT NULL,
    slot_id     VARCHAR(32) NOT NULL,
    failure_kind VARCHAR(64) NOT NULL,
    CONSTRAINT pk_retrieval_failed_slot PRIMARY KEY (run_id, slot_id),
    CONSTRAINT fk_retrieval_failed_slot_run FOREIGN KEY (run_id)
        REFERENCES retrieval_run (run_id) ON DELETE CASCADE
);
