-- Tiered weight metadata model: single source of truth for tier weights.
-- T3 (base 5.0, max 8.0) >> T2 (base 2.5, max 4.0) >> T1 (base 1.0, max 1.5).
-- The numeric tier constants live ONLY in this table; every other layer reads them.

CREATE TABLE IF NOT EXISTS weight_tier (
    tier_code   VARCHAR(2)   NOT NULL,
    base_weight NUMERIC(4, 2) NOT NULL,
    max_weight  NUMERIC(4, 2) NOT NULL,
    CONSTRAINT pk_weight_tier PRIMARY KEY (tier_code),
    CONSTRAINT ck_weight_tier_code CHECK (tier_code IN ('T1', 'T2', 'T3')),
    CONSTRAINT ck_weight_tier_positive CHECK (base_weight > 0 AND max_weight > 0),
    CONSTRAINT ck_weight_tier_base_le_max CHECK (base_weight <= max_weight)
);

INSERT INTO weight_tier (tier_code, base_weight, max_weight) VALUES
    ('T1', 1.00, 1.50),
    ('T2', 2.50, 4.00),
    ('T3', 5.00, 8.00)
ON CONFLICT (tier_code) DO NOTHING;

CREATE TABLE IF NOT EXISTS entity_weight (
    entity_code VARCHAR(128)  NOT NULL,
    tier_code   VARCHAR(2)    NOT NULL,
    base_weight NUMERIC(4, 2) NOT NULL,
    max_weight  NUMERIC(4, 2) NOT NULL,
    CONSTRAINT pk_entity_weight PRIMARY KEY (entity_code),
    CONSTRAINT fk_entity_weight_tier FOREIGN KEY (tier_code)
        REFERENCES weight_tier (tier_code),
    CONSTRAINT ck_entity_weight_positive CHECK (base_weight > 0 AND max_weight > 0),
    CONSTRAINT ck_entity_weight_base_le_max CHECK (base_weight <= max_weight)
);

CREATE INDEX IF NOT EXISTS ix_entity_weight_tier ON entity_weight (tier_code);
