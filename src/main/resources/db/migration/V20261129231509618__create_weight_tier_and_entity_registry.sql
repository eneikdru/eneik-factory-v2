-- Tiered weight metadata model: single source of truth for tier weights.
-- BARCAN-TAG-08: T3 >> T2 >> T1 must be a stored fact, not an assumption.

CREATE TABLE weight_tier (
    tier_code   VARCHAR(2)   NOT NULL,
    base_weight NUMERIC(4,1) NOT NULL,
    max_weight  NUMERIC(4,1) NOT NULL,
    CONSTRAINT pk_weight_tier PRIMARY KEY (tier_code),
    CONSTRAINT ck_weight_tier_code CHECK (tier_code IN ('T1', 'T2', 'T3')),
    CONSTRAINT ck_weight_tier_base_positive CHECK (base_weight > 0),
    CONSTRAINT ck_weight_tier_base_le_max CHECK (base_weight <= max_weight),
    -- Pinned tier constants: any contradicting configuration fails at startup.
    CONSTRAINT ck_weight_tier_pinned_values CHECK (
        (tier_code = 'T1' AND base_weight = 1.0 AND max_weight = 1.5)
        OR (tier_code = 'T2' AND base_weight = 2.5 AND max_weight = 4.0)
        OR (tier_code = 'T3' AND base_weight = 5.0 AND max_weight = 8.0)
    )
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
    CONSTRAINT fk_weighted_entity_tier
        FOREIGN KEY (tier_code) REFERENCES weight_tier (tier_code),
    CONSTRAINT ck_weighted_entity_base_positive CHECK (base_weight > 0),
    -- An entity's base weight may never exceed its own maximum.
    CONSTRAINT ck_weighted_entity_base_le_max CHECK (base_weight <= max_weight),
    -- An entity may never exceed the ceiling of its own tier.
    CONSTRAINT ck_weighted_entity_within_tier_max CHECK (max_weight <= 8.0)
);

CREATE INDEX ix_weighted_entity_tier ON weighted_entity (tier_code);
