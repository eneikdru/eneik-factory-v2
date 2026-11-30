-- Retrieval telemetry: persist every retrieval decision for audit and calibration.
-- Normalized to 3NF: run-level facts in retrieval_run, per-selection facts in
-- retrieval_selection. Retention purge of old runs cascades to their selections
-- without touching newer runs.

CREATE TABLE retrieval_run (
    id              BIGSERIAL    PRIMARY KEY,
    run_id          UUID         NOT NULL UNIQUE,
    status          VARCHAR(16)  NOT NULL,
    degraded        BOOLEAN      NOT NULL DEFAULT FALSE,
    failed_slot_id  VARCHAR(32),
    created_at      TIMESTAMPTZ  NOT NULL DEFAULT now(),
    CONSTRAINT retrieval_run_status_chk
        CHECK (status IN ('COMPLETED', 'DEGRADED', 'FAILED')),
    CONSTRAINT retrieval_run_degraded_chk
        CHECK ((status = 'DEGRADED') = (failed_slot_id IS NOT NULL))
);

CREATE INDEX retrieval_run_created_at_idx
    ON retrieval_run (created_at);

CREATE TABLE retrieval_selection (
    id                BIGSERIAL     PRIMARY KEY,
    run_id            UUID          NOT NULL,
    slot_id           VARCHAR(32)   NOT NULL,
    effective_weight  NUMERIC(6,3)  NOT NULL,
    tie_break         VARCHAR(64)   NOT NULL,
    created_at        TIMESTAMPTZ   NOT NULL DEFAULT now(),
    CONSTRAINT retrieval_selection_run_fk
        FOREIGN KEY (run_id) REFERENCES retrieval_run (run_id)
        ON DELETE CASCADE,
    CONSTRAINT retrieval_selection_weight_chk
        CHECK (effective_weight >= 0 AND effective_weight <= 8.000),
    CONSTRAINT retrieval_selection_unique
        UNIQUE (run_id, slot_id)
);

-- Supports the weight-ordered filter-by-run query.
CREATE INDEX retrieval_selection_run_weight_idx
    ON retrieval_selection (run_id, effective_weight DESC, slot_id);
