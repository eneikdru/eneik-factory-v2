-- Retrieval audit schema: persists retrieval decisions for calibration and A/B comparison.
-- Reserved Flyway version V20261129223429786 (orchestrator-assigned, unique by construction).
--
-- Design notes (BARCAN-TAG-08):
--  * retrieval_run is the aggregate root of one retrieval execution. It carries the
--    degraded marker so a failed slot load is recorded as degraded, never as failed.
--  * retrieval_selection stores one selected slot per row with its effective weight
--    and the tie-break that resolved ordering. Weight is NUMERIC(6,4) so that the
--    T3 ceiling (8.0) and T1 floor (1.0) are representable without float drift.
--  * retrieval_slot_failure records slot ids that could not be loaded for a run.
--  * ON DELETE CASCADE from run to children keeps retention purges referentially safe:
--    deleting an expired run removes exactly its own children and nothing newer.

CREATE TABLE retrieval_run (
    run_id          VARCHAR(64)  NOT NULL,
    started_at      TIMESTAMP    NOT NULL,
    completed_at    TIMESTAMP    NULL,
    degraded        BOOLEAN      NOT NULL DEFAULT FALSE,
    degraded_reason VARCHAR(512) NULL,
    CONSTRAINT pk_retrieval_run PRIMARY KEY (run_id),
    CONSTRAINT ck_retrieval_run_degraded_reason
        CHECK (degraded = FALSE OR degraded_reason IS NOT NULL)
);

CREATE TABLE retrieval_selection (
    selection_id    BIGINT       NOT NULL AUTO_INCREMENT,
    run_id          VARCHAR(64)  NOT NULL,
    slot_id         VARCHAR(32)  NOT NULL,
    entity_id       VARCHAR(32)  NOT NULL,
    effective_weight NUMERIC(6,4) NOT NULL,
    tie_break       VARCHAR(64)  NOT NULL,
    selection_rank  INTEGER      NOT NULL,
    CONSTRAINT pk_retrieval_selection PRIMARY KEY (selection_id),
    CONSTRAINT fk_retrieval_selection_run
        FOREIGN KEY (run_id) REFERENCES retrieval_run (run_id) ON DELETE CASCADE,
    CONSTRAINT uq_retrieval_selection_run_slot UNIQUE (run_id, slot_id),
    CONSTRAINT ck_retrieval_selection_weight_positive CHECK (effective_weight > 0),
    CONSTRAINT ck_retrieval_selection_rank_positive CHECK (selection_rank > 0)
);

CREATE INDEX ix_retrieval_selection_run_weight
    ON retrieval_selection (run_id, effective_weight DESC, selection_rank ASC);

CREATE TABLE retrieval_slot_failure (
    failure_id      BIGINT       NOT NULL AUTO_INCREMENT,
    run_id          VARCHAR(64)  NOT NULL,
    slot_id         VARCHAR(32)  NOT NULL,
    failure_reason  VARCHAR(512) NOT NULL,
    CONSTRAINT pk_retrieval_slot_failure PRIMARY KEY (failure_id),
    CONSTRAINT fk_retrieval_slot_failure_run
        FOREIGN KEY (run_id) REFERENCES retrieval_run (run_id) ON DELETE CASCADE,
    CONSTRAINT uq_retrieval_slot_failure_run_slot UNIQUE (run_id, slot_id)
);

CREATE INDEX ix_retrieval_run_started_at ON retrieval_run (started_at);
