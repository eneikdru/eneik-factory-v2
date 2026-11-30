-- Tiered weight metadata model: single source of truth for tier base/max weights
-- and per-entity tier assignment.
-- Invariants enforced at storage level:
--   * tier domain is closed: T1, T2, T3 only
--   * base_weight > 0 and max_weight > 0
--   * base_weight <= max_weight (an entity can never start above its own ceiling)
--   * entity.tier must reference an existing tier row (FK)

CREATE TABLE IF NOT EXISTS weight_tier (
    tier_code   VARCHAR(2)   NOT NULL,
    base_weight NUMERIC(6,2) NOT NULL,
    max_weight  NUMERIC(6,2) NOT NULL,
    CONSTRAINT pk_weight_tier PRIMARY KEY (tier_code),
    CONSTRAINT ck_weight_tier_code CHECK (tier_code IN ('T1', 'T2', 'T3')),
    CONSTRAINT ck_weight_tier_base_positive CHECK (base_weight > 0),
    CONSTRAINT ck_weight_tier_max_positive CHECK (max_weight > 0),
    CONSTRAINT ck_weight_tier_base_le_max CHECK (base_weight <= max_weight)
);

CREATE TABLE IF NOT EXISTS entity_registry (
    entity_code VARCHAR(128) NOT NULL,
    tier_code   VARCHAR(2)   NOT NULL,
    CONSTRAINT pk_entity_registry PRIMARY KEY (entity_code),
    CONSTRAINT fk_entity_registry_tier
        FOREIGN KEY (tier_code) REFERENCES weight_tier (tier_code)
);

CREATE INDEX IF NOT EXISTS ix_entity_registry_tier_code
    ON entity_registry (tier_code);

-- Canonical tier table. T3 >> T2 >> T1 by construction.
INSERT INTO weight_tier (tier_code, base_weight, max_weight)
VALUES ('T1', 1.00, 1.50)
ON CONFLICT (tier_code) DO NOTHING;

INSERT INTO weight_tier (tier_code, base_weight, max_weight)
VALUES ('T2', 2.50, 4.00)
ON CONFLICT (tier_code) DO NOTHING;

INSERT INTO weight_tier (tier_code, base_weight, max_weight)
VALUES ('T3', 5.00, 8.00)
ON CONFLICT (tier_code) DO NOTHING;
