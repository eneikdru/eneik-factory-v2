-- Retrieval audit schema: persist every retrieval decision (selected slot ids,
-- effective weights, tie-break applied) so later calibration and A/B comparison
-- have real evidence to work from.
--
-- Acceptance criteria encoded here:
--   * a completed run stores selected slot ids, effective weights, tie-break
--   * a failed slot load marks the run degraded (not failed) and records the
--     failed slot id
--   * selections for a run are returned in weight order (index below)
--   * retention purge removes old runs without breaking referential integrity
--     of newer runs (children deleted before parents, window-scoped)

CREATE TABLE retrieval_run (
    run_id            VARCHAR(64)  NOT NULL,
    started_at        TIMESTAMP    NOT NULL,
    completed_at      TIMESTAMP    NULL,
    status            VARCHAR(16)  NOT NULL,
    degraded          BOOLEAN      NOT NULL DEFAULT FALSE,
    failed_slot_id    VARCHAR(32)  NULL,
    tie_break         VARCHAR(64)  NULL,
    CONSTRAINT pk_retrieval_run PRIMARY KEY (run_id),
    CONSTRAINT ck_retrieval_run_status
        CHECK (status IN ('RUNNING', 'COMPLETED', 'DEGRADED', 'FAILED')),
    CONSTRAINT ck_retrieval_run_degraded_consistency
        CHECK ((degraded = FALSE AND failed_slot_id IS NULL)
            OR (degraded = TRUE  AND failed_slot_id IS NOT NULL))
);

CREATE TABLE retrieval_selection (
    selection_id      BIGINT       NOT NULL AUTO_INCREMENT,
    run_id            VARCHAR(64)  NOT NULL,
    slot_id           VARCHAR(32)  NOT NULL,
    effective_weight  DECIMAL(10, 4) NOT NULL,
    rank_position     INTEGER      NOT NULL,
    tie_break         VARCHAR(64)  NULL,
    CONSTRAINT pk_retrieval_selection PRIMARY KEY (selection_id),
    CONSTRAINT fk_retrieval_selection_run
        FOREIGN KEY (run_id) REFERENCES retrieval_run (run_id)
        ON DELETE CASCADE,
    CONSTRAINT uq_retrieval_selection_run_slot UNIQUE (run_id, slot_id),
    CONSTRAINT ck_retrieval_selection_weight_non_negative
        CHECK (effective_weight >= 0),
    CONSTRAINT ck_retrieval_selection_rank_positive
        CHECK (rank_position >= 1)
);

-- Supports "all selections for that run, in weight order" without a sort.
CREATE INDEX idx_retrieval_selection_run_weight
    ON retrieval_selection (run_id, effective_weight DESC, rank_position ASC);

-- Supports retention scans by age.
CREATE INDEX idx_retrieval_run_started_at
    ON retrieval_run (started_at);
