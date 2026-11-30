-- Retrieval audit schema: persist every retrieval decision (selected slots,
-- effective weights, tie-break applied) so calibration and A/B comparison have
-- real evidence to work from.

CREATE TABLE retrieval_run (
    run_id          VARCHAR(64)  NOT NULL,
    started_at      TIMESTAMP    NOT NULL,
    completed_at    TIMESTAMP    NULL,
    degraded        BOOLEAN      NOT NULL DEFAULT FALSE,
    failed_slot_id  VARCHAR(64)  NULL,
    CONSTRAINT pk_retrieval_run PRIMARY KEY (run_id),
    CONSTRAINT ck_retrieval_run_failed_slot
        CHECK ((degraded = FALSE AND failed_slot_id IS NULL)
            OR (degraded = TRUE  AND failed_slot_id IS NOT NULL))
);

CREATE TABLE retrieval_selection (
    selection_id      BIGINT       NOT NULL AUTO_INCREMENT,
    run_id            VARCHAR(64)  NOT NULL,
    slot_id           VARCHAR(64)  NOT NULL,
    effective_weight  DECIMAL(10, 4) NOT NULL,
    tie_break         VARCHAR(64)  NOT NULL,
    selected_at       TIMESTAMP    NOT NULL,
    CONSTRAINT pk_retrieval_selection PRIMARY KEY (selection_id),
    CONSTRAINT fk_retrieval_selection_run
        FOREIGN KEY (run_id) REFERENCES retrieval_run (run_id)
        ON DELETE CASCADE,
    CONSTRAINT uq_retrieval_selection_run_slot UNIQUE (run_id, slot_id),
    CONSTRAINT ck_retrieval_selection_weight CHECK (effective_weight >= 0)
);

CREATE INDEX ix_retrieval_selection_run_weight
    ON retrieval_selection (run_id, effective_weight DESC, slot_id);

CREATE INDEX ix_retrieval_run_started_at
    ON retrieval_run (started_at);
