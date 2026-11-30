-- Tiered weight metadata model: single source of truth for tier base/max weights.
-- BARCAN-TAG-08: tier constants live here and nowhere else.

CREATE TABLE weight_tier (
    tier_code   VARCHAR(2)   NOT NULL,
    base_weight NUMERIC(4,1) NOT NULL,
    max_weight  NUMERIC(4,1) NOT NULL,
    CONSTRAINT pk_weight_tier PRIMARY KEY (tier_code),
    CONSTRAINT ck_weight_tier_code CHECK (tier_code IN ('T1', 'T2', 'T3')),
    CONSTRAINT ck_weight_tier_positive CHECK (base_weight > 0 AND max_weight > 0),
    CONSTRAINT ck_weight_tier_base_le_max CHECK (base_weight <= max_weight)
);

INSERT INTO weight_tier (tier_code, base_weight, max_weight) VALUES
    ('T1', 1.0, 1.5),
    ('T2', 2.5, 4.0),
    ('T3', 5.0, 8.0);

-- Canonical tier values are immutable: any UPDATE that contradicts them fails.
CREATE OR REPLACE FUNCTION weight_tier_canonical_guard() RETURNS trigger AS $$
BEGIN
    IF (NEW.tier_code = 'T1' AND (NEW.base_weight <> 1.0 OR NEW.max_weight <> 1.5))
       OR (NEW.tier_code = 'T2' AND (NEW.base_weight <> 2.5 OR NEW.max_weight <> 4.0))
       OR (NEW.tier_code = 'T3' AND (NEW.base_weight <> 5.0 OR NEW.max_weight <> 8.0)) THEN
        RAISE EXCEPTION 'weight_tier % contradicts canonical base/max weights', NEW.tier_code;
    END IF;
    RETURN NEW;
END;
$$ LANGUAGE plpgsql;

CREATE TRIGGER trg_weight_tier_canonical
    BEFORE UPDATE ON weight_tier
    FOR EACH ROW EXECUTE FUNCTION weight_tier_canonical_guard();

CREATE TABLE entity_weight_registry (
    entity_code VARCHAR(128)  NOT NULL,
    tier_code   VARCHAR(2)    NOT NULL,
    base_weight NUMERIC(4,1)  NOT NULL,
    max_weight  NUMERIC(4,1)  NOT NULL,
    CONSTRAINT pk_entity_weight_registry PRIMARY KEY (entity_code),
    CONSTRAINT fk_entity_weight_registry_tier
        FOREIGN KEY (tier_code) REFERENCES weight_tier (tier_code),
    CONSTRAINT ck_entity_weight_registry_positive
        CHECK (base_weight > 0 AND max_weight > 0),
    CONSTRAINT ck_entity_weight_registry_base_le_max
        CHECK (base_weight <= max_weight)
);

CREATE INDEX ix_entity_weight_registry_tier
    ON entity_weight_registry (tier_code);
