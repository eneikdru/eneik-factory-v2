-- Retrieval audit schema: persist every retrieval decision for calibration and A/B comparison.
-- Reserved Flyway version V20261129223429786 (orchestrator-assigned, unique by construction).

CREATE TABLE retrieval_run (
    run_id            VARCHAR(64)  NOT NULL,
    query_text        TEXT         NULL,
    tie_break         VARCHAR(64)  NOT NULL,
    degraded          BOOLEAN      NOT NULL DEFAULT FALSE,
    created_at        TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT pk_retrieval_run PRIMARY KEY (run_id)
);

CREATE TABLE retrieval_selection (
    selection_id      BIGINT       NOT NULL AUTO_INCREMENT,
    run_id            VARCHAR(64)  NOT NULL,
    slot_id           VARCHAR(32)  NOT NULL,
    entity_id         VARCHAR(32)  NULL,
    effective_weight  DECIMAL(10,4) NOT NULL,
    rank_position     INTEGER      NOT NULL,
    created_at        TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT pk_retrieval_selection PRIMARY KEY (selection_id),
    CONSTRAINT fk_retrieval_selection_run FOREIGN KEY (run_id)
        REFERENCES retrieval_run (run_id) ON DELETE CASCADE,
    CONSTRAINT uq_retrieval_selection_run_slot UNIQUE (run_id, slot_id),
    CONSTRAINT ck_retrieval_selection_weight_nonneg CHECK (effective_weight >= 0),
    CONSTRAINT ck_retrieval_selection_rank_positive CHECK (rank_position > 0)
);

CREATE INDEX idx_retrieval_selection_run_weight
    ON retrieval_selection (run_id, effective_weight DESC, rank_position ASC);

CREATE TABLE retrieval_failed_slot (
    failure_id        BIGINT       NOT NULL AUTO_INCREMENT,
    run_id            VARCHAR(64)  NOT NULL,
    slot_id           VARCHAR(32)  NOT NULL,
    reason            VARCHAR(255) NULL,
    created_at        TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT pk_retrieval_failed_slot PRIMARY KEY (failure_id),
    CONSTRAINT fk_retrieval_failed_slot_run FOREIGN KEY (run_id)
        REFERENCES retrieval_run (run_id) ON DELETE CASCADE,
    CONSTRAINT uq_retrieval_failed_slot_run_slot UNIQUE (run_id, slot_id)
);

CREATE INDEX idx_retrieval_failed_slot_run ON retrieval_failed_slot (run_id);

CREATE INDEX idx_retrieval_run_created_at ON retrieval_run (created_at);
