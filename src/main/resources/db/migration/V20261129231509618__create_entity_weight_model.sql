-- Tiered weight metadata model: single-source tier table + entity weight columns.
-- Tier constants are seeded here once; application code reads them, never re-declares them.

CREATE TABLE entity_tier (
    tier_code   VARCHAR(2)   NOT NULL,
    base_weight NUMERIC(4,2) NOT NULL,
    max_weight  NUMERIC(4,2) NOT NULL,
    CONSTRAINT pk_entity_tier PRIMARY KEY (tier_code),
    CONSTRAINT ck_entity_tier_code CHECK (tier_code IN ('T1', 'T2', 'T3')),
    CONSTRAINT ck_entity_tier_bounds CHECK (base_weight > 0 AND base_weight <= max_weight),
    CONSTRAINT ck_entity_tier_t1 CHECK (tier_code <> 'T1' OR (base_weight = 1.0 AND max_weight = 1.5)),
    CONSTRAINT ck_entity_tier_t2 CHECK (tier_code <> 'T2' OR (base_weight = 2.5 AND max_weight = 4.0)),
    CONSTRAINT ck_entity_tier_t3 CHECK (tier_code <> 'T3' OR (base_weight = 5.0 AND max_weight = 8.0))
);

INSERT INTO entity_tier (tier_code, base_weight, max_weight) VALUES
    ('T3', 5.0, 8.0),
    ('T2', 2.5, 4.0),
    ('T1', 1.0, 1.5);

CREATE TABLE entity_weight (
    entity_code VARCHAR(64)  NOT NULL,
    tier_code   VARCHAR(2)   NOT NULL,
    base_weight NUMERIC(4,2) NOT NULL,
    max_weight  NUMERIC(4,2) NOT NULL,
    CONSTRAINT pk_entity_weight PRIMARY KEY (entity_code),
    CONSTRAINT fk_entity_weight_tier FOREIGN KEY (tier_code) REFERENCES entity_tier (tier_code),
    CONSTRAINT ck_entity_weight_base_le_max CHECK (base_weight <= max_weight),
    CONSTRAINT ck_entity_weight_t1_ceiling CHECK (tier_code <> 'T1' OR max_weight <= 1.5)
);

CREATE INDEX ix_entity_weight_tier ON entity_weight (tier_code);
