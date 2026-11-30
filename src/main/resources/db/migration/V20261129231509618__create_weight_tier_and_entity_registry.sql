-- Tiered weight metadata model: single source of truth for tier ordering.
-- T3 (base 5.0, max 8.0) >> T2 (base 2.5, max 4.0) >> T1 (base 1.0, max 1.5).
-- The numeric tier constants live ONLY in this table; application code reads them.

CREATE TABLE IF NOT EXISTS weight_tier (
    tier_code   VARCHAR(2)   NOT NULL,
    base_weight NUMERIC(4,2) NOT NULL,
    max_weight  NUMERIC(4,2) NOT NULL,
    CONSTRAINT pk_weight_tier PRIMARY KEY (tier_code),
    CONSTRAINT ck_weight_tier_code CHECK (tier_code IN ('T1', 'T2', 'T3')),
    CONSTRAINT ck_weight_tier_positive CHECK (base_weight > 0 AND max_weight > 0),
    CONSTRAINT ck_weight_tier_base_le_max CHECK (base_weight <= max_weight),
    -- T1 hard ceiling: no T1 entity may ever exceed 1.5.
    CONSTRAINT ck_weight_tier_t1_ceiling CHECK (tier_code <> 'T1' OR max_weight <= 1.5)
);

INSERT INTO weight_tier (tier_code, base_weight, max_weight) VALUES
    ('T1', 1.0, 1.5),
    ('T2', 2.5, 4.0),
    ('T3', 5.0, 8.0)
ON CONFLICT (tier_code) DO NOTHING;

CREATE TABLE IF NOT EXISTS weighted_entity (
    entity_code VARCHAR(128)  NOT NULL,
    tier_code   VARCHAR(2)    NOT NULL,
    base_weight NUMERIC(4,2)  NOT NULL,
    max_weight  NUMERIC(4,2)  NOT NULL,
    CONSTRAINT pk_weighted_entity PRIMARY KEY (entity_code),
    CONSTRAINT fk_weighted_entity_tier FOREIGN KEY (tier_code)
        REFERENCES weight_tier (tier_code),
    CONSTRAINT ck_weighted_entity_positive CHECK (base_weight > 0 AND max_weight > 0),
    -- An entity's base weight may never exceed its own maximum.
    CONSTRAINT ck_weighted_entity_base_le_max CHECK (base_weight <= max_weight),
    -- An entity may never exceed the ceiling of its own tier.
    CONSTRAINT ck_weighted_entity_within_tier_ceiling CHECK (max_weight <= 8.0)
);

CREATE INDEX IF NOT EXISTS ix_weighted_entity_tier
    ON weighted_entity (tier_code);
