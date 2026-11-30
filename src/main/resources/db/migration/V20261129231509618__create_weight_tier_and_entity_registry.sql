-- Tiered weight metadata model: single source of truth for tier base/max weights.
-- T3 >> T2 >> T1. Numeric constants live here and nowhere else.

CREATE TABLE weight_tier (
    tier_code   VARCHAR(8)   NOT NULL PRIMARY KEY,
    base_weight NUMERIC(6,2) NOT NULL,
    max_weight  NUMERIC(6,2) NOT NULL,
    CONSTRAINT ck_weight_tier_code CHECK (tier_code IN ('T1', 'T2', 'T3')),
    CONSTRAINT ck_weight_tier_positive CHECK (base_weight > 0 AND max_weight > 0),
    CONSTRAINT ck_weight_tier_base_le_max CHECK (base_weight <= max_weight)
);

INSERT INTO weight_tier (tier_code, base_weight, max_weight) VALUES
    ('T1', 1.00, 1.50),
    ('T2', 2.50, 4.00),
    ('T3', 5.00, 8.00);

CREATE TABLE entity_registry (
    entity_code VARCHAR(128) NOT NULL PRIMARY KEY,
    tier_code   VARCHAR(8)   NOT NULL,
    CONSTRAINT fk_entity_registry_tier FOREIGN KEY (tier_code) REFERENCES weight_tier (tier_code)
);

CREATE INDEX ix_entity_registry_tier ON entity_registry (tier_code);
