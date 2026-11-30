-- Tiered weight model for entities and patterns.
-- Tier semantics (from the epic brief):
--   T3 modern entities: base 5.0, ceiling 8.0
--   T2 transitional:   base 2.5, ceiling 4.0
--   T1 classical floor: base 1.0, hard ceiling 1.5
-- Every ranking decision must be reproducible from stored state, therefore the
-- computed effective weight is persisted alongside its inputs and timestamp.

CREATE TABLE entity_weight (
    id                BIGSERIAL    PRIMARY KEY,
    entity_ref        VARCHAR(64)  NOT NULL,
    tier              VARCHAR(2)   NOT NULL,
    base_weight       NUMERIC(6,3) NOT NULL,
    max_weight        NUMERIC(6,3) NOT NULL,
    effective_weight  NUMERIC(6,3) NOT NULL,
    computed_at       TIMESTAMPTZ  NOT NULL DEFAULT now(),
    superseded_at     TIMESTAMPTZ  NULL,
    previous_id       BIGINT       NULL,

    CONSTRAINT entity_weight_tier_allowed
        CHECK (tier IN ('T1', 'T2', 'T3')),

    -- base weight may never exceed the ceiling for the row
    CONSTRAINT entity_weight_base_le_max
        CHECK (base_weight <= max_weight),

    -- T1 has a hard ceiling of exactly 1.5; any higher value is rejected
    CONSTRAINT entity_weight_t1_hard_ceiling
        CHECK (tier <> 'T1' OR max_weight <= 1.5),

    -- T2 ceiling is 4.0, T3 ceiling is 8.0
    CONSTRAINT entity_weight_t2_ceiling
        CHECK (tier <> 'T2' OR max_weight <= 4.0),
    CONSTRAINT entity_weight_t3_ceiling
        CHECK (tier <> 'T3' OR max_weight <= 8.0),

    -- effective weight is bounded by the ceiling it was computed under
    CONSTRAINT entity_weight_effective_le_max
        CHECK (effective_weight <= max_weight),

    CONSTRAINT entity_weight_previous_fk
        FOREIGN KEY (previous_id) REFERENCES entity_weight (id)
);

-- At most one live (non-superseded) weight row per entity.
CREATE UNIQUE INDEX entity_weight_one_live_per_entity
    ON entity_weight (entity_ref)
    WHERE superseded_at IS NULL;

-- Lookup path for ranking: live rows ordered by effective weight.
CREATE INDEX entity_weight_live_effective_idx
    ON entity_weight (effective_weight DESC)
    WHERE superseded_at IS NULL;

-- History lookup path for a single entity.
CREATE INDEX entity_weight_entity_history_idx
    ON entity_weight (entity_ref, computed_at DESC);
