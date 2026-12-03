-- Consolidated retrieval telemetry and audit schema.
-- Normalized (3NF): run-level facts in retrieval_run, per-slot facts in retrieval_selection.

CREATE TABLE retrieval_run (
    id              BIGSERIAL PRIMARY KEY,
    run_key         VARCHAR(128) NOT NULL UNIQUE,
    query_hash      CHAR(64),
    status          VARCHAR(16)  NOT NULL,
    tie_break       VARCHAR(64),
    degraded_reason VARCHAR(512),
    failed_slot_id  VARCHAR(64),
    created_at      TIMESTAMPTZ  NOT NULL DEFAULT now(),
    CONSTRAINT retrieval_run_status_chk
        CHECK (status IN ('COMPLETED', 'DEGRADED', 'FAILED'))
);

CREATE TABLE retrieval_selection (
    id               BIGSERIAL PRIMARY KEY,
    run_id           BIGINT           NOT NULL,
    slot_id          VARCHAR(64)      NOT NULL,
    tier             VARCHAR(8),
    base_weight      NUMERIC(6, 3),
    effective_weight DOUBLE PRECISION NOT NULL,
    tie_break        VARCHAR(64),
    rank_position    INTEGER,
    selected         BOOLEAN          NOT NULL DEFAULT TRUE,
    failure_reason   VARCHAR(512),
    created_at       TIMESTAMPTZ      NOT NULL DEFAULT now(),
    CONSTRAINT retrieval_selection_run_fk
        FOREIGN KEY (run_id) REFERENCES retrieval_run (id) ON DELETE CASCADE,
    CONSTRAINT retrieval_selection_run_slot_uq
        UNIQUE (run_id, slot_id),
    CONSTRAINT ck_retrieval_selection_tier
        CHECK (tier IS NULL OR tier IN ('T1', 'T2', 'T3')),
    CONSTRAINT ck_retrieval_selection_rank
        CHECK (rank_position IS NULL OR rank_position >= 1)
);

CREATE INDEX retrieval_selection_run_weight_idx
    ON retrieval_selection (run_id, effective_weight DESC, slot_id);

CREATE INDEX retrieval_run_created_at_idx
    ON retrieval_run (created_at);
