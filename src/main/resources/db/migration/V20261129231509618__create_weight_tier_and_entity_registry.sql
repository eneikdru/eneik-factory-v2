-- Tiered weight metadata model: single source of truth for tier base/max weights
-- and the registry of entities that carry a tier.
-- Idempotent by construction: prior parallel branches may already have created
-- tables with these names, so every statement is guarded.

CREATE TABLE IF NOT EXISTS weight_tier (
    tier_code   VARCHAR(2)   NOT NULL,
    base_weight NUMERIC(6,3) NOT NULL,
    max_weight  NUMERIC(6,3) NOT NULL,
    CONSTRAINT pk_weight_tier PRIMARY KEY (tier_code),
    CONSTRAINT ck_weight_tier_code CHECK (tier_code IN ('T1', 'T2', 'T3')),
    CONSTRAINT ck_weight_tier_positive CHECK (base_weight > 0 AND max_weight > 0),
    CONSTRAINT ck_weight_tier_base_le_max CHECK (base_weight <= max_weight),
    CONSTRAINT ck_weight_tier_canonical_values CHECK (
        (tier_code = 'T1' AND base_weight = 1.0 AND max_weight = 1.5)
        OR (tier_code = 'T2' AND base_weight = 2.5 AND max_weight = 4.0)
        OR (tier_code = 'T3' AND base_weight = 5.0 AND max_weight = 8.0)
    )
);

INSERT INTO weight_tier (tier_code, base_weight, max_weight)
VALUES
    ('T1', 1.0, 1.5),
    ('T2', 2.5, 4.0),
    ('T3', 5.0, 8.0)
ON CONFLICT (tier_code) DO NOTHING;

CREATE TABLE IF NOT EXISTS weighted_entity (
    entity_code VARCHAR(128)  NOT NULL,
    tier_code   VARCHAR(2)    NOT NULL,
    base_weight NUMERIC(6,3)  NOT NULL,
    max_weight  NUMERIC(6,3)  NOT NULL,
    CONSTRAINT pk_weighted_entity PRIMARY KEY (entity_code),
    CONSTRAINT fk_weighted_entity_tier FOREIGN KEY (tier_code)
        REFERENCES weight_tier (tier_code),
    CONSTRAINT ck_weighted_entity_positive CHECK (base_weight > 0 AND max_weight > 0),
    CONSTRAINT ck_weighted_entity_base_le_max CHECK (base_weight <= max_weight)
);

CREATE INDEX IF NOT EXISTS ix_weighted_entity_tier
    ON weighted_entity (tier_code);
