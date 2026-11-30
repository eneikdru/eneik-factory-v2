-- Single source of truth for tier weights and the weighted entity registry.
-- Tier ordering T3 > T2 > T1 is a stored fact, not a code assumption.

CREATE TABLE IF NOT EXISTS weight_tier (
    tier_code   VARCHAR(2)   PRIMARY KEY,
    base_weight NUMERIC(4,2) NOT NULL,
    max_weight  NUMERIC(4,2) NOT NULL,
    CONSTRAINT weight_tier_code_allowed
        CHECK (tier_code IN ('T1', 'T2', 'T3')),
    CONSTRAINT weight_tier_base_positive
        CHECK (base_weight > 0),
    CONSTRAINT weight_tier_max_not_below_base
        CHECK (max_weight >= base_weight)
);

INSERT INTO weight_tier (tier_code, base_weight, max_weight)
VALUES
    ('T1', 1.0, 1.5),
    ('T2', 2.5, 4.0),
    ('T3', 5.0, 8.0)
ON CONFLICT (tier_code) DO NOTHING;

CREATE TABLE IF NOT EXISTS entity_registry (
    entity_code VARCHAR(128) PRIMARY KEY,
    tier_code   VARCHAR(2)   NOT NULL,
    base_weight NUMERIC(4,2) NOT NULL,
    max_weight  NUMERIC(4,2) NOT NULL,
    CONSTRAINT entity_registry_tier_fk
        FOREIGN KEY (tier_code) REFERENCES weight_tier (tier_code),
    CONSTRAINT entity_registry_base_positive
        CHECK (base_weight > 0),
    CONSTRAINT entity_registry_base_not_above_max
        CHECK (base_weight <= max_weight)
);

CREATE INDEX IF NOT EXISTS idx_entity_registry_tier
    ON entity_registry (tier_code);
