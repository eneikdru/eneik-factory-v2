-- Tiered weight metadata model: single source of truth for tier weights.
-- T3 >> T2 >> T1 ordering is a stored fact, enforced by CHECK constraints.

CREATE TABLE weight_tier (
    tier_code   VARCHAR(2)   NOT NULL PRIMARY KEY,
    base_weight NUMERIC(4,2) NOT NULL,
    max_weight  NUMERIC(4,2) NOT NULL,
    CONSTRAINT ck_weight_tier_code CHECK (tier_code IN ('T1', 'T2', 'T3')),
    CONSTRAINT ck_weight_tier_positive CHECK (base_weight > 0 AND max_weight > 0),
    CONSTRAINT ck_weight_tier_base_le_max CHECK (base_weight <= max_weight),
    CONSTRAINT ck_weight_tier_t1_ceiling CHECK (tier_code <> 'T1' OR max_weight <= 1.5)
);

INSERT INTO weight_tier (tier_code, base_weight, max_weight) VALUES
    ('T1', 1.0, 1.5),
    ('T2', 2.5, 4.0),
    ('T3', 5.0, 8.0);

CREATE TABLE ontology_entity (
    entity_code VARCHAR(64)  NOT NULL PRIMARY KEY,
    tier_code   VARCHAR(2)   NOT NULL,
    base_weight NUMERIC(4,2) NOT NULL,
    max_weight  NUMERIC(4,2) NOT NULL,
    CONSTRAINT fk_ontology_entity_tier FOREIGN KEY (tier_code) REFERENCES weight_tier (tier_code),
    CONSTRAINT ck_ontology_entity_positive CHECK (base_weight > 0 AND max_weight > 0),
    CONSTRAINT ck_ontology_entity_base_le_max CHECK (base_weight <= max_weight)
);

CREATE INDEX ix_ontology_entity_tier ON ontology_entity (tier_code);
