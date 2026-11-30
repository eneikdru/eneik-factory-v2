-- Retrieval telemetry: persist every retrieval decision for audit and calibration.
-- Normalized (3NF): run-level facts in retrieval_run, per-slot facts in retrieval_selection.

CREATE TABLE retrieval_run (
    id              BIGSERIAL PRIMARY KEY,
    run_key         VARCHAR(128) NOT NULL UNIQUE,
    status          VARCHAR(16)  NOT NULL,
    tie_break       VARCHAR(64),
    degraded_reason VARCHAR(512),
    created_at      TIMESTAMPTZ  NOT NULL DEFAULT now(),
    CONSTRAINT retrieval_run_status_chk
        CHECK (status IN ('COMPLETED', 'DEGRADED', 'FAILED'))
);

CREATE TABLE retrieval_selection (
    id               BIGSERIAL PRIMARY KEY,
    run_id           BIGINT       NOT NULL,
    slot_id          VARCHAR(64)  NOT NULL,
    effective_weight DOUBLE PRECISION NOT NULL,
    selected         BOOLEAN      NOT NULL DEFAULT TRUE,
    failure_reason   VARCHAR(512),
    created_at       TIMESTAMPTZ  NOT NULL DEFAULT now(),
    CONSTRAINT retrieval_selection_run_fk
        FOREIGN KEY (run_id) REFERENCES retrieval_run (id) ON DELETE CASCADE,
    CONSTRAINT retrieval_selection_run_slot_uq
        UNIQUE (run_id, slot_id)
);

-- Serves the "all selections for a run, in weight order" query.
CREATE INDEX retrieval_selection_run_weight_idx
    ON retrieval_selection (run_id, effective_weight DESC, slot_id);

-- Serves retention purge by age.
CREATE INDEX retrieval_run_created_at_idx
    ON retrieval_run (created_at);
