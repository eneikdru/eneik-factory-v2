-- Retrieval decision audit schema (canonical, single migration at this version).
-- Persists every retrieval run and each slot selection with its effective weight
-- and the tie-break that was applied, so calibration and A/B comparison have evidence.
--
-- Normalized to 3NF: run-level facts live in retrieval_run, per-slot facts in
-- retrieval_selection. Referential integrity is enforced by a cascading foreign
-- key so retention purges never orphan newer runs.

CREATE TABLE retrieval_run (
    run_id            VARCHAR(128) NOT NULL,
    query_hash        CHAR(64)     NOT NULL,
    status            VARCHAR(16)  NOT NULL,
    tie_break         VARCHAR(64),
    degraded_reason   VARCHAR(512),
    failed_slot_id    VARCHAR(64),
    created_at        TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT pk_retrieval_run PRIMARY KEY (run_id),
    CONSTRAINT ck_retrieval_run_status
        CHECK (status IN ('COMPLETED', 'DEGRADED')),
    CONSTRAINT ck_retrieval_run_degraded
        CHECK (
            (status = 'COMPLETED' AND failed_slot_id IS NULL AND degraded_reason IS NULL)
            OR (status = 'DEGRADED' AND failed_slot_id IS NOT NULL)
        )
);

-- Serves retention purge by age.
CREATE INDEX ix_retrieval_run_created_at ON retrieval_run (created_at);

CREATE TABLE retrieval_selection (
    selection_id      BIGINT       NOT NULL AUTO_INCREMENT,
    run_id            VARCHAR(128) NOT NULL,
    slot_id           VARCHAR(64)  NOT NULL,
    tier              VARCHAR(8)   NOT NULL,
    base_weight       DECIMAL(6,3) NOT NULL,
    effective_weight  DECIMAL(6,3) NOT NULL,
    selected          BOOLEAN      NOT NULL DEFAULT TRUE,
    failure_reason    VARCHAR(512),
    rank_position     INT          NOT NULL,
    created_at        TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT pk_retrieval_selection PRIMARY KEY (selection_id),
    CONSTRAINT fk_retrieval_selection_run
        FOREIGN KEY (run_id) REFERENCES retrieval_run (run_id)
        ON DELETE CASCADE,
    CONSTRAINT uq_retrieval_selection_run_slot UNIQUE (run_id, slot_id),
    CONSTRAINT ck_retrieval_selection_tier
        CHECK (tier IN ('T1', 'T2', 'T3')),
    CONSTRAINT ck_retrieval_selection_weights
        CHECK (base_weight > 0 AND effective_weight >= 0),
    CONSTRAINT ck_retrieval_selection_rank
        CHECK (rank_position >= 1),
    CONSTRAINT ck_retrieval_selection_failed
        CHECK (
            (selected = TRUE AND failure_reason IS NULL)
            OR (selected = FALSE AND failure_reason IS NOT NULL)
        )
);

-- Serves the "all selections for a run, in weight order" query.
CREATE INDEX ix_retrieval_selection_run_weight
    ON retrieval_selection (run_id, effective_weight DESC, rank_position ASC);
