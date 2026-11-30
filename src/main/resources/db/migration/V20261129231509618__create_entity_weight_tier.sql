-- Single source of truth for tiered weight metadata.
-- T3 >> T2 >> T1 is a stored fact, not an assumption repeated across code.
CREATE TABLE entity_weight_tier (
    tier_code   VARCHAR(8)   NOT NULL,
    base_weight NUMERIC(6,2) NOT NULL,
    max_weight  NUMERIC(6,2) NOT NULL,
    CONSTRAINT pk_entity_weight_tier PRIMARY KEY (tier_code),
    CONSTRAINT ck_entity_weight_tier_code CHECK (tier_code IN ('T1', 'T2', 'T3')),
    CONSTRAINT ck_entity_weight_tier_positive CHECK (base_weight > 0 AND max_weight > 0),
    CONSTRAINT ck_entity_weight_tier_ordering CHECK (base_weight <= max_weight)
);

INSERT INTO entity_weight_tier (tier_code, base_weight, max_weight) VALUES
    ('T1', 1.0, 1.5),
    ('T2', 2.5, 4.0),
    ('T3', 5.0, 8.0);
