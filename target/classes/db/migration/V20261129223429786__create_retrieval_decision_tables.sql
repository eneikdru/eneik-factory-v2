-- Retrieval decision audit schema (BARCAN-TAG-08)
-- Stores one row per retrieval run plus one row per selected slot, so that
-- calibration and A/B comparison have real evidence to work from.

CREATE TABLE retrieval_run (
    run_id          VARCHAR(64)  NOT NULL,
    query_hash      VARCHAR(64)  NOT NULL,
    tie_break       VARCHAR(64)  NOT NULL,
    degraded        BOOLEAN      NOT NULL DEFAULT FALSE,
    failed_slot_id  VARCHAR(32)  NULL,
    created_at      TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT pk_retrieval_run PRIMARY KEY (run_id)
);

CREATE INDEX idx_retrieval_run_created_at ON retrieval_run (created_at);

CREATE TABLE retrieval_selection (
    selection_id     BIGINT       NOT NULL AUTO_INCREMENT,
    run_id           VARCHAR(64)  NOT NULL,
    slot_id          VARCHAR(32)  NOT NULL,
    effective_weight DOUBLE       NOT NULL,
    rank_position    INTEGER      NOT NULL,
    CONSTRAINT pk_retrieval_selection PRIMARY KEY (selection_id),
    CONSTRAINT fk_retrieval_selection_run
        FOREIGN KEY (run_id) REFERENCES retrieval_run (run_id)
        ON DELETE CASCADE
);

CREATE INDEX idx_retrieval_selection_run_weight
    ON retrieval_selection (run_id, effective_weight DESC);
