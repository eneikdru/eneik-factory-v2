-- Tiered weight metadata model: single source of truth for tier base/max weights.
-- BARCAN-TAG-08: numeric tier constants appear here and nowhere else.

CREATE TABLE IF NOT EXISTS weight_tier (
    tier_code   VARCHAR(2)   NOT NULL,
    base_weight NUMERIC(4,2) NOT NULL,
    max_weight  NUMERIC(4,2) NOT NULL,
    CONSTRAINT pk_weight_tier PRIMARY KEY (tier_code),
    CONSTRAINT ck_weight_tier_code CHECK (tier_code IN ('T1', 'T2', 'T3')),
    CONSTRAINT ck_weight_tier_positive CHECK (base_weight > 0 AND max_weight > 0),
    CONSTRAINT ck_weight_tier_ordering CHECK (base_weight <= max_weight)
);

-- The one and only place the tier numbers are written down.
INSERT INTO weight_tier (tier_code, base_weight, max_weight)
VALUES
    ('T3', 5.0, 8.0),
    ('T2', 2.5, 4.0),
    ('T1', 1.0, 1.5)
ON CONFLICT (tier_code) DO NOTHING;

CREATE TABLE IF NOT EXISTS entity_weight (
    entity_code VARCHAR(128) NOT NULL,
    tier_code   VARCHAR(2)   NOT NULL,
    base_weight NUMERIC(4,2) NOT NULL,
    max_weight  NUMERIC(4,2) NOT NULL,
    CONSTRAINT pk_entity_weight PRIMARY KEY (entity_code),
    CONSTRAINT fk_entity_weight_tier FOREIGN KEY (tier_code) REFERENCES weight_tier (tier_code),
    CONSTRAINT ck_entity_weight_positive CHECK (base_weight > 0 AND max_weight > 0),
    CONSTRAINT ck_entity_weight_ordering CHECK (base_weight <= max_weight)
);

-- T1 can never exceed its hard ceiling of 1.5, whatever the runtime multiplier is.
CREATE OR REPLACE FUNCTION enforce_t1_hard_ceiling()
RETURNS TRIGGER AS $$
BEGIN
    IF NEW.tier_code = 'T1' AND NEW.max_weight > 1.5 THEN
        RAISE EXCEPTION 'entity % violates T1 hard ceiling', NEW.entity_code;
    END IF;
    RETURN NEW;
END;
$$ LANGUAGE plpgsql;

DROP TRIGGER IF EXISTS trg_entity_weight_t1_ceiling ON entity_weight;
CREATE TRIGGER trg_entity_weight_t1_ceiling
    BEFORE INSERT OR UPDATE ON entity_weight
    FOR EACH ROW EXECUTE FUNCTION enforce_t1_hard_ceiling();
