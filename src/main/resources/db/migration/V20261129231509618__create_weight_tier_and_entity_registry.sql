-- Tiered weight metadata model: single source of truth for tier constants.
-- T3 (base 5.0, max 8.0) >> T2 (base 2.5, max 4.0) >> T1 (base 1.0, hard ceiling 1.5).
-- The numeric constants live here and nowhere else; application code reads them.

CREATE TABLE weight_tier (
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
    ('T3', 5.00, 8.00);

-- T1 is a hard ceiling: no runtime multiplier may lift it above 1.5.
ALTER TABLE weight_tier
    ADD CONSTRAINT ck_weight_tier_t1_hard_ceiling
    CHECK (tier_code <> 'T1' OR max_weight = 1.50);

CREATE TABLE entity_registry (
    entity_code VARCHAR(128)  NOT NULL,
    tier_code   VARCHAR(2)    NOT NULL,
    base_weight NUMERIC(4, 2) NOT NULL,
    max_weight  NUMERIC(4, 2) NOT NULL,
    CONSTRAINT pk_entity_registry PRIMARY KEY (entity_code),
    CONSTRAINT fk_entity_registry_tier
        FOREIGN KEY (tier_code) REFERENCES weight_tier (tier_code),
    CONSTRAINT ck_entity_registry_positive
        CHECK (base_weight > 0 AND max_weight > 0),
    CONSTRAINT ck_entity_registry_base_le_max
        CHECK (base_weight <= max_weight)
);

CREATE INDEX ix_entity_registry_tier ON entity_registry (tier_code);
