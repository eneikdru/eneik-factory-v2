-- Tiered weight model for entities and patterns.
-- Persists tier, base weight, ceiling (max weight) and computed effective weight
-- so that every ranking decision can be reproduced from stored state.

CREATE TABLE entity_weight (
    entity_id        VARCHAR(64)  NOT NULL,
    tier             VARCHAR(2)   NOT NULL,
    base_weight      NUMERIC(6,3) NOT NULL,
    max_weight       NUMERIC(6,3) NOT NULL,
    effective_weight NUMERIC(6,3) NOT NULL,
    updated_at       TIMESTAMP WITH TIME ZONE NOT NULL,
    CONSTRAINT pk_entity_weight PRIMARY KEY (entity_id),
    CONSTRAINT ck_entity_weight_tier
        CHECK (tier IN ('T1', 'T2', 'T3')),
    CONSTRAINT ck_entity_weight_base_le_max
        CHECK (base_weight <= max_weight),
    CONSTRAINT ck_entity_weight_effective_le_max
        CHECK (effective_weight <= max_weight),
    CONSTRAINT ck_entity_weight_base_positive
        CHECK (base_weight > 0),
    -- T1 is the classical floor: hard ceiling of exactly 1.5.
    CONSTRAINT ck_entity_weight_t1_ceiling
        CHECK (tier <> 'T1' OR max_weight = 1.5),
    -- T2 transitional layer: ceiling 4.0.
    CONSTRAINT ck_entity_weight_t2_ceiling
        CHECK (tier <> 'T2' OR max_weight = 4.0),
    -- T3 modern entities: ceiling 8.0.
    CONSTRAINT ck_entity_weight_t3_ceiling
        CHECK (tier <> 'T3' OR max_weight = 8.0)
);

CREATE INDEX ix_entity_weight_tier_effective
    ON entity_weight (tier, effective_weight DESC);

-- Append-only history of effective weights: a recomputation inserts a new row
-- instead of overwriting the previous value.
CREATE TABLE entity_weight_history (
    history_id       BIGSERIAL    NOT NULL,
    entity_id        VARCHAR(64)  NOT NULL,
    tier             VARCHAR(2)   NOT NULL,
    base_weight      NUMERIC(6,3) NOT NULL,
    max_weight       NUMERIC(6,3) NOT NULL,
    effective_weight NUMERIC(6,3) NOT NULL,
    recorded_at      TIMESTAMP WITH TIME ZONE NOT NULL,
    CONSTRAINT pk_entity_weight_history PRIMARY KEY (history_id),
    CONSTRAINT fk_entity_weight_history_entity
        FOREIGN KEY (entity_id) REFERENCES entity_weight (entity_id),
    CONSTRAINT ck_entity_weight_history_tier
        CHECK (tier IN ('T1', 'T2', 'T3')),
    CONSTRAINT ck_entity_weight_history_base_le_max
        CHECK (base_weight <= max_weight),
    CONSTRAINT ck_entity_weight_history_effective_le_max
        CHECK (effective_weight <= max_weight)
);

CREATE INDEX ix_entity_weight_history_entity_recorded
    ON entity_weight_history (entity_id, recorded_at DESC);
