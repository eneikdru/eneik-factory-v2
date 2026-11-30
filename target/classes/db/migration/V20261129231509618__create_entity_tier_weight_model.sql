-- Single source of truth for tier weights.
-- T3 >> T2 >> T1 ordering is a stored fact, not a repeated code assumption.

CREATE TABLE entity_tier (
    tier_code   VARCHAR(2)   NOT NULL,
    base_weight NUMERIC(4,2) NOT NULL,
    max_weight  NUMERIC(4,2) NOT NULL,
    CONSTRAINT pk_entity_tier PRIMARY KEY (tier_code),
    CONSTRAINT ck_entity_tier_code CHECK (tier_code IN ('T1', 'T2', 'T3')),
    CONSTRAINT ck_entity_tier_positive CHECK (base_weight > 0 AND max_weight > 0),
    CONSTRAINT ck_entity_tier_base_le_max CHECK (base_weight <= max_weight)
);

INSERT INTO entity_tier (tier_code, base_weight, max_weight) VALUES
    ('T1', 1.00, 1.50),
    ('T2', 2.50, 4.00),
    ('T3', 5.00, 8.00);

CREATE TABLE entity_registry (
    entity_code VARCHAR(64)  NOT NULL,
    tier_code   VARCHAR(2)   NOT NULL,
    CONSTRAINT pk_entity_registry PRIMARY KEY (entity_code),
    CONSTRAINT fk_entity_registry_tier FOREIGN KEY (tier_code)
        REFERENCES entity_tier (tier_code)
);
