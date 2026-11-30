-- Tiered weight model for entities and patterns.
-- Tier T3: base 5.0, ceiling 8.0
-- Tier T2: base 2.5, ceiling 4.0
-- Tier T1: base 1.0, hard ceiling 1.5

CREATE TABLE entity_weight (
    entity_id        VARCHAR(64)  PRIMARY KEY,
    tier             VARCHAR(2)   NOT NULL,
    base_weight      NUMERIC(6,3) NOT NULL,
    max_weight       NUMERIC(6,3) NOT NULL,
    effective_weight NUMERIC(6,3) NOT NULL,
    updated_at       TIMESTAMPTZ  NOT NULL DEFAULT now(),
    CONSTRAINT entity_weight_tier_valid CHECK (tier IN ('T1', 'T2', 'T3')),
    CONSTRAINT entity_weight_base_le_max CHECK (base_weight <= max_weight),
    CONSTRAINT entity_weight_effective_le_max CHECK (effective_weight <= max_weight),
    CONSTRAINT entity_weight_base_positive CHECK (base_weight > 0),
    CONSTRAINT entity_weight_t1_ceiling CHECK (tier <> 'T1' OR max_weight <= 1.5),
    CONSTRAINT entity_weight_t2_ceiling CHECK (tier <> 'T2' OR max_weight <= 4.0),
    CONSTRAINT entity_weight_t3_ceiling CHECK (tier <> 'T3' OR max_weight <= 8.0)
);

CREATE INDEX entity_weight_tier_idx ON entity_weight (tier);

-- Append-only history: recomputation inserts a new row instead of overwriting.
CREATE TABLE entity_weight_history (
    history_id       BIGSERIAL    PRIMARY KEY,
    entity_id        VARCHAR(64)  NOT NULL,
    tier             VARCHAR(2)   NOT NULL,
    base_weight      NUMERIC(6,3) NOT NULL,
    max_weight       NUMERIC(6,3) NOT NULL,
    effective_weight NUMERIC(6,3) NOT NULL,
    computed_at      TIMESTAMPTZ  NOT NULL DEFAULT now(),
    CONSTRAINT entity_weight_history_tier_valid CHECK (tier IN ('T1', 'T2', 'T3')),
    CONSTRAINT entity_weight_history_base_le_max CHECK (base_weight <= max_weight),
    CONSTRAINT entity_weight_history_effective_le_max CHECK (effective_weight <= max_weight),
    CONSTRAINT entity_weight_history_t1_ceiling CHECK (tier <> 'T1' OR max_weight <= 1.5),
    CONSTRAINT entity_weight_history_t2_ceiling CHECK (tier <> 'T2' OR max_weight <= 4.0),
    CONSTRAINT entity_weight_history_t3_ceiling CHECK (tier <> 'T3' OR max_weight <= 8.0)
);

CREATE INDEX entity_weight_history_entity_idx
    ON entity_weight_history (entity_id, computed_at DESC);

-- History is append-only: block UPDATE and DELETE at the database level.
CREATE OR REPLACE FUNCTION entity_weight_history_append_only()
RETURNS TRIGGER AS $$
BEGIN
    RAISE EXCEPTION 'entity_weight_history is append-only';
END;
$$ LANGUAGE plpgsql;

CREATE TRIGGER entity_weight_history_no_update
    BEFORE UPDATE ON entity_weight_history
    FOR EACH ROW EXECUTE FUNCTION entity_weight_history_append_only();

CREATE TRIGGER entity_weight_history_no_delete
    BEFORE DELETE ON entity_weight_history
    FOR EACH ROW EXECUTE FUNCTION entity_weight_history_append_only();
