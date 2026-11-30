-- Tiered weight metadata model: single source of truth for tier weights.
-- T3 >> T2 >> T1. T1 has a hard ceiling of 1.5 that no runtime multiplier may exceed.

CREATE TABLE weight_tier (
    tier_code   VARCHAR(8)   NOT NULL PRIMARY KEY,
    base_weight NUMERIC(6,3) NOT NULL,
    max_weight  NUMERIC(6,3) NOT NULL,
    CONSTRAINT weight_tier_base_positive CHECK (base_weight > 0),
    CONSTRAINT weight_tier_max_not_below_base CHECK (max_weight >= base_weight)
);

INSERT INTO weight_tier (tier_code, base_weight, max_weight) VALUES
    ('T1', 1.000, 1.500),
    ('T2', 2.500, 4.000),
    ('T3', 5.000, 8.000);

CREATE TABLE entity_weight (
    entity_code VARCHAR(64)  NOT NULL PRIMARY KEY,
    tier_code   VARCHAR(8)   NOT NULL,
    CONSTRAINT entity_weight_tier_fk FOREIGN KEY (tier_code) REFERENCES weight_tier (tier_code)
);

CREATE INDEX entity_weight_tier_idx ON entity_weight (tier_code);
