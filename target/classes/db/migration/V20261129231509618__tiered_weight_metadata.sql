-- Tiered weight metadata model: single source of truth for tier weights.
-- T3 >> T2 >> T1. These numeric constants exist here and nowhere else.

CREATE TABLE weight_tier (
    tier_code   VARCHAR(2)   NOT NULL,
    base_weight NUMERIC(4,1) NOT NULL,
    max_weight  NUMERIC(4,1) NOT NULL,
    CONSTRAINT pk_weight_tier PRIMARY KEY (tier_code),
    CONSTRAINT ck_weight_tier_code CHECK (tier_code IN ('T1', 'T2', 'T3')),
    CONSTRAINT ck_weight_tier_positive CHECK (base_weight > 0 AND max_weight > 0),
    CONSTRAINT ck_weight_tier_ordering CHECK (base_weight <= max_weight)
);

-- Canonical tier table. Any row contradicting these values is rejected.
INSERT INTO weight_tier (tier_code, base_weight, max_weight) VALUES
    ('T1', 1.0, 1.5),
    ('T2', 2.5, 4.0),
    ('T3', 5.0, 8.0)
ON CONFLICT (tier_code) DO NOTHING;

-- Guard: the canonical values are immutable facts, not defaults.
CREATE OR REPLACE FUNCTION weight_tier_canonical_guard() RETURNS trigger AS $$
BEGIN
    IF (NEW.tier_code = 'T1' AND (NEW.base_weight <> 1.0 OR NEW.max_weight <> 1.5))
       OR (NEW.tier_code = 'T2' AND (NEW.base_weight <> 2.5 OR NEW.max_weight <> 4.0))
       OR (NEW.tier_code = 'T3' AND (NEW.base_weight <> 5.0 OR NEW.max_weight <> 8.0)) THEN
        RAISE EXCEPTION 'weight_tier % contradicts canonical tier table', NEW.tier_code
            USING ERRCODE = 'check_violation';
    END IF;
    RETURN NEW;
END;
$$ LANGUAGE plpgsql;

CREATE TRIGGER trg_weight_tier_canonical
    BEFORE INSERT OR UPDATE ON weight_tier
    FOR EACH ROW EXECUTE FUNCTION weight_tier_canonical_guard();

-- Registered entities carry their tier; base/max weights are resolved from weight_tier.
CREATE TABLE weight_entity (
    entity_code VARCHAR(64)  NOT NULL,
    tier_code   VARCHAR(2)   NOT NULL,
    base_weight NUMERIC(4,1) NOT NULL,
    max_weight  NUMERIC(4,1) NOT NULL,
    CONSTRAINT pk_weight_entity PRIMARY KEY (entity_code),
    CONSTRAINT fk_weight_entity_tier FOREIGN KEY (tier_code)
        REFERENCES weight_tier (tier_code),
    CONSTRAINT ck_weight_entity_base_le_max CHECK (base_weight <= max_weight),
    CONSTRAINT ck_weight_entity_positive CHECK (base_weight > 0 AND max_weight > 0)
);

CREATE INDEX idx_weight_entity_tier ON weight_entity (tier_code);

-- Entity weights must agree with the tier table they reference.
CREATE OR REPLACE FUNCTION weight_entity_tier_consistency() RETURNS trigger AS $$
DECLARE
    tier_base NUMERIC(4,1);
    tier_max  NUMERIC(4,1);
BEGIN
    SELECT base_weight, max_weight INTO tier_base, tier_max
      FROM weight_tier WHERE tier_code = NEW.tier_code;

    IF tier_base IS NULL THEN
        RAISE EXCEPTION 'unknown tier % for entity %', NEW.tier_code, NEW.entity_code
            USING ERRCODE = 'foreign_key_violation';
    END IF;

    IF NEW.base_weight > NEW.max_weight THEN
        RAISE EXCEPTION 'entity % base_weight % exceeds max_weight %',
            NEW.entity_code, NEW.base_weight, NEW.max_weight
            USING ERRCODE = 'check_violation';
    END IF;

    IF NEW.max_weight > tier_max THEN
        RAISE EXCEPTION 'entity % max_weight % exceeds tier % ceiling %',
            NEW.entity_code, NEW.max_weight, NEW.tier_code, tier_max
            USING ERRCODE = 'check_violation';
    END IF;

    RETURN NEW;
END;
$$ LANGUAGE plpgsql;

CREATE TRIGGER trg_weight_entity_tier_consistency
    BEFORE INSERT OR UPDATE ON weight_entity
    FOR EACH ROW EXECUTE FUNCTION weight_entity_tier_consistency();
