-- Tiered weight metadata model: single source of truth for tier weights.
-- Tier ordering invariant: T3 (5.0/8.0) >> T2 (2.5/4.0) >> T1 (1.0/1.5).

CREATE TABLE weight_tier (
    tier_code      VARCHAR(2)   NOT NULL,
    base_weight    NUMERIC(6,2) NOT NULL,
    max_weight     NUMERIC(6,2) NOT NULL,
    CONSTRAINT pk_weight_tier PRIMARY KEY (tier_code),
    CONSTRAINT ck_weight_tier_code CHECK (tier_code IN ('T1', 'T2', 'T3')),
    CONSTRAINT ck_weight_tier_base_positive CHECK (base_weight > 0),
    CONSTRAINT ck_weight_tier_max_ge_base CHECK (max_weight >= base_weight)
);

INSERT INTO weight_tier (tier_code, base_weight, max_weight) VALUES
    ('T1', 1.0, 1.5),
    ('T2', 2.5, 4.0),
    ('T3', 5.0, 8.0);

CREATE TABLE entity_registry (
    entity_code    VARCHAR(128) NOT NULL,
    tier_code      VARCHAR(2)   NOT NULL,
    base_weight    NUMERIC(6,2) NOT NULL,
    max_weight     NUMERIC(6,2) NOT NULL,
    CONSTRAINT pk_entity_registry PRIMARY KEY (entity_code),
    CONSTRAINT fk_entity_registry_tier FOREIGN KEY (tier_code)
        REFERENCES weight_tier (tier_code),
    CONSTRAINT ck_entity_registry_base_positive CHECK (base_weight > 0),
    CONSTRAINT ck_entity_registry_max_ge_base CHECK (max_weight >= base_weight)
);

CREATE INDEX ix_entity_registry_tier ON entity_registry (tier_code);
