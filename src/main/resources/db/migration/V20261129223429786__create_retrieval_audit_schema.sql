-- Retrieval telemetry: persist every retrieval decision for audit and calibration.
-- Version reserved by the orchestrator: V20261129223429786.

CREATE TABLE IF NOT EXISTS retrieval_run (
    run_id          VARCHAR(64)  NOT NULL,
    query_text      VARCHAR(2048),
    degraded        BOOLEAN      NOT NULL DEFAULT FALSE,
    failed_slot_id  VARCHAR(64),
    created_at      TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT pk_retrieval_run PRIMARY KEY (run_id)
);

CREATE TABLE IF NOT EXISTS retrieval_selection (
    selection_id     BIGINT       NOT NULL AUTO_INCREMENT,
    run_id           VARCHAR(64)  NOT NULL,
    slot_id          VARCHAR(64)  NOT NULL,
    entity_id        VARCHAR(64),
    effective_weight NUMERIC(10, 4) NOT NULL,
    tie_break        VARCHAR(128) NOT NULL,
    rank_position    INTEGER      NOT NULL,
    created_at       TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT pk_retrieval_selection PRIMARY KEY (selection_id),
    CONSTRAINT fk_retrieval_selection_run
        FOREIGN KEY (run_id) REFERENCES retrieval_run (run_id)
        ON DELETE CASCADE
);

CREATE INDEX IF NOT EXISTS idx_retrieval_selection_run_weight
    ON retrieval_selection (run_id, effective_weight DESC, rank_position ASC);

CREATE INDEX IF NOT EXISTS idx_retrieval_run_created_at
    ON retrieval_run (created_at);
