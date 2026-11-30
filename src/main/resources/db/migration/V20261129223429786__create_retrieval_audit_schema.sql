-- Retrieval audit schema: persists every retrieval selection for calibration and A/B comparison.
-- Version reserved by orchestrator: V20261129223429786.

CREATE TABLE retrieval_run (
    run_id            VARCHAR(64)  NOT NULL,
    query_text        TEXT         NULL,
    degraded          BOOLEAN      NOT NULL DEFAULT FALSE,
    failed_slot_id    VARCHAR(64)  NULL,
    tie_break_applied VARCHAR(64)  NULL,
    created_at        TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT pk_retrieval_run PRIMARY KEY (run_id)
);

CREATE TABLE retrieval_selection (
    selection_id     BIGINT       NOT NULL AUTO_INCREMENT,
    run_id           VARCHAR(64)  NOT NULL,
    slot_id          VARCHAR(64)  NOT NULL,
    entity_id        VARCHAR(64)  NULL,
    effective_weight DOUBLE       NOT NULL,
    rank_position    INTEGER      NOT NULL,
    created_at       TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT pk_retrieval_selection PRIMARY KEY (selection_id),
    CONSTRAINT fk_retrieval_selection_run
        FOREIGN KEY (run_id) REFERENCES retrieval_run (run_id)
        ON DELETE CASCADE
);

CREATE INDEX idx_retrieval_selection_run_weight
    ON retrieval_selection (run_id, effective_weight DESC);

CREATE INDEX idx_retrieval_run_created_at
    ON retrieval_run (created_at);
