-- Retrieval decision audit schema.
-- Persists every retrieval run and each slot selection with its effective weight
-- and the tie-break that was applied, so calibration and A/B comparison have evidence.
-- Normalized (3NF): run-level facts in retrieval_run, per-slot facts in retrieval_selection.

CREATE TABLE retrieval_run (
    id              BIGSERIAL    PRIMARY KEY,
    run_key         VARCHAR(128) NOT NULL,
    status          VARCHAR(16)  NOT NULL,
    tie_break       VARCHAR(64),
    degraded_reason VARCHAR(512),
    created_at      TIMESTAMPTZ  NOT NULL DEFAULT now(),
    CONSTRAINT retrieval_run_run_key_uq UNIQUE (run_key),
    CONSTRAINT retrieval_run_status_chk
        CHECK (status IN ('COMPLETED', 'DEGRADED', 'FAILED')),
    CONSTRAINT retrieval_run_degraded_chk
        CHECK (
            (status = 'COMPLETED' AND degraded_reason IS NULL)
            OR (status = 'DEGRADED' AND degraded_reason IS NOT NULL)
            OR (status = 'FAILED')
        )
);

-- Serves retention purge by age.
CREATE INDEX retrieval_run_created_at_idx
    ON retrieval_run (created_at);

CREATE TABLE retrieval_selection (
    id               BIGSERIAL        PRIMARY KEY,
    run_id           BIGINT           NOT NULL,
    slot_id          VARCHAR(64)      NOT NULL,
    effective_weight DOUBLE PRECISION NOT NULL,
    selected         BOOLEAN          NOT NULL DEFAULT TRUE,
    failure_reason   VARCHAR(512),
    created_at       TIMESTAMPTZ      NOT NULL DEFAULT now(),
    CONSTRAINT retrieval_selection_run_fk
        FOREIGN KEY (run_id) REFERENCES retrieval_run (id) ON DELETE CASCADE,
    CONSTRAINT retrieval_selection_run_slot_uq
        UNIQUE (run_id, slot_id),
    CONSTRAINT retrieval_selection_weight_chk
        CHECK (effective_weight >= 0),
    CONSTRAINT retrieval_selection_failure_chk
        CHECK (
            (selected = TRUE AND failure_reason IS NULL)
            OR (selected = FALSE AND failure_reason IS NOT NULL)
        )
);

-- Serves the "all selections for a run, in weight order" query.
CREATE INDEX retrieval_selection_run_weight_idx
    ON retrieval_selection (run_id, effective_weight DESC, slot_id ASC);
