-- Retrieval audit schema: persist every retrieval decision (selected slots,
-- effective weights, tie-break applied) plus failed slot loads, so later
-- calibration and A/B comparison have real evidence to work from.

CREATE TABLE retrieval_run (
    id              BIGSERIAL    PRIMARY KEY,
    run_key         VARCHAR(128) NOT NULL UNIQUE,
    query_text      TEXT         NOT NULL,
    degraded        BOOLEAN      NOT NULL DEFAULT FALSE,
    created_at      TIMESTAMPTZ  NOT NULL DEFAULT now()
);

CREATE TABLE retrieval_selection (
    id               BIGSERIAL     PRIMARY KEY,
    run_id           BIGINT        NOT NULL REFERENCES retrieval_run (id) ON DELETE CASCADE,
    slot_id          VARCHAR(32)   NOT NULL,
    tier             VARCHAR(2)    NOT NULL,
    effective_weight NUMERIC(6, 4) NOT NULL,
    tie_break        VARCHAR(64)   NOT NULL,
    rank             INTEGER       NOT NULL,
    CONSTRAINT retrieval_selection_tier_chk
        CHECK (tier IN ('T1', 'T2', 'T3')),
    CONSTRAINT retrieval_selection_weight_chk
        CHECK (
            (tier = 'T1' AND effective_weight >= 0 AND effective_weight <= 1.5)
            OR (tier = 'T2' AND effective_weight >= 0 AND effective_weight <= 4.0)
            OR (tier = 'T3' AND effective_weight >= 0 AND effective_weight <= 8.0)
        ),
    CONSTRAINT retrieval_selection_rank_chk CHECK (rank >= 0),
    CONSTRAINT retrieval_selection_run_slot_uniq UNIQUE (run_id, slot_id)
);

CREATE INDEX retrieval_selection_run_weight_idx
    ON retrieval_selection (run_id, effective_weight DESC, rank ASC);

CREATE TABLE retrieval_failed_slot (
    id          BIGSERIAL   PRIMARY KEY,
    run_id      BIGINT      NOT NULL REFERENCES retrieval_run (id) ON DELETE CASCADE,
    slot_id     VARCHAR(32) NOT NULL,
    reason      TEXT        NOT NULL,
    created_at  TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT retrieval_failed_slot_run_slot_uniq UNIQUE (run_id, slot_id)
);

CREATE INDEX retrieval_failed_slot_run_idx
    ON retrieval_failed_slot (run_id);

CREATE INDEX retrieval_run_created_at_idx
    ON retrieval_run (created_at);
