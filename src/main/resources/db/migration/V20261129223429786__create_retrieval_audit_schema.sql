-- Retrieval audit schema: persists every retrieval decision (selected slot ids,
-- effective weights, tie-break applied) so calibration and A/B comparison have
-- real evidence. A failed slot load marks the run degraded rather than failed.

CREATE TABLE retrieval_run (
    run_id          VARCHAR(64)  NOT NULL,
    status          VARCHAR(16)  NOT NULL,
    degraded_reason VARCHAR(255),
    created_at      TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT pk_retrieval_run PRIMARY KEY (run_id),
    CONSTRAINT ck_retrieval_run_status
        CHECK (status IN ('COMPLETED', 'DEGRADED'))
);

CREATE TABLE retrieval_selection (
    selection_id     BIGINT       NOT NULL AUTO_INCREMENT,
    run_id           VARCHAR(64)  NOT NULL,
    slot_id          VARCHAR(32)  NOT NULL,
    effective_weight DOUBLE       NOT NULL,
    tie_break        VARCHAR(64)  NOT NULL,
    failed           BOOLEAN      NOT NULL DEFAULT FALSE,
    CONSTRAINT pk_retrieval_selection PRIMARY KEY (selection_id),
    CONSTRAINT fk_retrieval_selection_run
        FOREIGN KEY (run_id) REFERENCES retrieval_run (run_id)
        ON DELETE CASCADE,
    CONSTRAINT ck_retrieval_selection_weight
        CHECK (effective_weight >= 0.0)
);

-- Supports "all selections for that run, in weight order".
CREATE INDEX idx_retrieval_selection_run_weight
    ON retrieval_selection (run_id, effective_weight DESC, selection_id ASC);

-- Supports retention purge by age without scanning the whole table.
CREATE INDEX idx_retrieval_run_created_at
    ON retrieval_run (created_at);
