-- Tiered weight metadata model: single source of truth for tier weights.
-- T3 >> T2 >> T1 is a stored fact, not an assumption repeated across code.

CREATE TABLE entity_tier_weight (
    tier_code   VARCHAR(2)   NOT NULL,
    base_weight NUMERIC(6,3) NOT NULL,
    max_weight  NUMERIC(6,3) NOT NULL,
    CONSTRAINT pk_entity_tier_weight PRIMARY KEY (tier_code),
    CONSTRAINT ck_entity_tier_weight_tier CHECK (tier_code IN ('T1', 'T2', 'T3')),
    CONSTRAINT ck_entity_tier_weight_positive CHECK (base_weight > 0 AND max_weight > 0),
    CONSTRAINT ck_entity_tier_weight_order CHECK (base_weight <= max_weight)
);

INSERT INTO entity_tier_weight (tier_code, base_weight, max_weight) VALUES
    ('T1', 1.000, 1.500),
    ('T2', 2.500, 4.000),
    ('T3', 5.000, 8.000);

CREATE TABLE entity_weight_registry (
    entity_code VARCHAR(128) NOT NULL,
    tier_code   VARCHAR(2)   NOT NULL,
    base_weight NUMERIC(6,3) NOT NULL,
    max_weight  NUMERIC(6,3) NOT NULL,
    CONSTRAINT pk_entity_weight_registry PRIMARY KEY (entity_code),
    CONSTRAINT fk_entity_weight_registry_tier
        FOREIGN KEY (tier_code) REFERENCES entity_tier_weight (tier_code),
    CONSTRAINT ck_entity_weight_registry_positive CHECK (base_weight > 0 AND max_weight > 0),
    CONSTRAINT ck_entity_weight_registry_order CHECK (base_weight <= max_weight)
);

CREATE INDEX ix_entity_weight_registry_tier ON entity_weight_registry (tier_code);
