-- Tiered weight metadata model: single source of truth for tier base/max weights.
-- BARCAN-TAG-08: T3 >> T2 >> T1 is a stored fact, not a repeated code assumption.

CREATE TABLE weight_tier (
    tier_code   VARCHAR(2)   NOT NULL,
    base_weight NUMERIC(4,1) NOT NULL,
    max_weight  NUMERIC(4,1) NOT NULL,
    CONSTRAINT pk_weight_tier PRIMARY KEY (tier_code),
    CONSTRAINT ck_weight_tier_code CHECK (tier_code IN ('T1', 'T2', 'T3')),
    CONSTRAINT ck_weight_tier_positive CHECK (base_weight > 0 AND max_weight > 0),
    CONSTRAINT ck_weight_tier_base_le_max CHECK (base_weight <= max_weight)
);

INSERT INTO weight_tier (tier_code, base_weight, max_weight) VALUES
    ('T1', 1.0, 1.5),
    ('T2', 2.5, 4.0),
    ('T3', 5.0, 8.0);

CREATE TABLE weighted_entity (
    entity_code VARCHAR(128)  NOT NULL,
    tier_code   VARCHAR(2)    NOT NULL,
    base_weight NUMERIC(4,1)  NOT NULL,
    max_weight  NUMERIC(4,1)  NOT NULL,
    CONSTRAINT pk_weighted_entity PRIMARY KEY (entity_code),
    CONSTRAINT fk_weighted_entity_tier FOREIGN KEY (tier_code)
        REFERENCES weight_tier (tier_code),
    CONSTRAINT ck_weighted_entity_positive CHECK (base_weight > 0 AND max_weight > 0),
    CONSTRAINT ck_weighted_entity_base_le_max CHECK (base_weight <= max_weight)
);

CREATE INDEX ix_weighted_entity_tier ON weighted_entity (tier_code);
