-- Canonical tiered weight metadata model.
-- Single source of truth for tier base/max weights and per-entity tier assignment.
-- Invariants enforced at the storage layer (Russell type discipline / Martin-Löf proofs):
--   * weight_tier holds exactly the three tiers T1, T2, T3 with their fixed base/max weights.
--   * entity_registry.tier is a FK to weight_tier, so an unknown tier cannot be stored.
--   * entity_registry.base_weight <= entity_registry.max_weight is a CHECK, not a convention.

CREATE TABLE weight_tier (
    tier_code   VARCHAR(2)   NOT NULL,
    base_weight NUMERIC(4,1) NOT NULL,
    max_weight  NUMERIC(4,1) NOT NULL,
    CONSTRAINT pk_weight_tier PRIMARY KEY (tier_code),
    CONSTRAINT ck_weight_tier_code CHECK (tier_code IN ('T1', 'T2', 'T3')),
    CONSTRAINT ck_weight_tier_base_positive CHECK (base_weight > 0),
    CONSTRAINT ck_weight_tier_max_ge_base CHECK (max_weight >= base_weight),
    -- Pin the exact tier table values so a contradicting configuration fails at write time.
    CONSTRAINT ck_weight_tier_t1 CHECK (
        tier_code <> 'T1' OR (base_weight = 1.0 AND max_weight = 1.5)
    ),
    CONSTRAINT ck_weight_tier_t2 CHECK (
        tier_code <> 'T2' OR (base_weight = 2.5 AND max_weight = 4.0)
    ),
    CONSTRAINT ck_weight_tier_t3 CHECK (
        tier_code <> 'T3' OR (base_weight = 5.0 AND max_weight = 8.0)
    )
);

INSERT INTO weight_tier (tier_code, base_weight, max_weight) VALUES
    ('T1', 1.0, 1.5),
    ('T2', 2.5, 4.0),
    ('T3', 5.0, 8.0);

CREATE TABLE entity_registry (
    entity_code VARCHAR(128)  NOT NULL,
    tier_code   VARCHAR(2)    NOT NULL,
    base_weight NUMERIC(4,1)  NOT NULL,
    max_weight  NUMERIC(4,1)  NOT NULL,
    CONSTRAINT pk_entity_registry PRIMARY KEY (entity_code),
    CONSTRAINT fk_entity_registry_tier
        FOREIGN KEY (tier_code) REFERENCES weight_tier (tier_code),
    CONSTRAINT ck_entity_registry_base_positive CHECK (base_weight > 0),
    CONSTRAINT ck_entity_registry_base_le_max CHECK (base_weight <= max_weight)
);

CREATE INDEX ix_entity_registry_tier_code ON entity_registry (tier_code);
