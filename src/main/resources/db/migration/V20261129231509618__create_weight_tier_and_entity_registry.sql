-- Tiered weight metadata model: single source of truth for tier weights.
-- BARCAN-TAG-08: T3 >> T2 >> T1 is a stored fact, not a repeated assumption.
-- Rollback: U20261129231509618__drop_weight_tier_and_entity_registry.sql

CREATE TABLE IF NOT EXISTS weight_tier (
    tier_code   VARCHAR(2)   NOT NULL,
    base_weight NUMERIC(4,1) NOT NULL,
    max_weight  NUMERIC(4,1) NOT NULL,
    rank_order  SMALLINT     NOT NULL,
    CONSTRAINT pk_weight_tier PRIMARY KEY (tier_code),
    CONSTRAINT ck_weight_tier_code CHECK (tier_code IN ('T1', 'T2', 'T3')),
    CONSTRAINT ck_weight_tier_positive CHECK (base_weight > 0 AND max_weight > 0),
    CONSTRAINT ck_weight_tier_base_le_max CHECK (base_weight <= max_weight),
    CONSTRAINT uq_weight_tier_rank UNIQUE (rank_order)
);

-- Canonical tier table. Any configuration contradicting these values fails
-- validation at startup (see WeightModelLoader) and here at the storage layer.
INSERT INTO weight_tier (tier_code, base_weight, max_weight, rank_order)
VALUES
    ('T1', 1.0, 1.5, 1),
    ('T2', 2.5, 4.0, 2),
    ('T3', 5.0, 8.0, 3)
ON CONFLICT (tier_code) DO NOTHING;

CREATE TABLE IF NOT EXISTS entity_registry (
    entity_code VARCHAR(128)  NOT NULL,
    tier_code   VARCHAR(2)    NOT NULL,
    base_weight NUMERIC(4,1)  NOT NULL,
    max_weight  NUMERIC(4,1)  NOT NULL,
    created_at  TIMESTAMPTZ   NOT NULL DEFAULT now(),
    updated_at  TIMESTAMPTZ   NOT NULL DEFAULT now(),
    CONSTRAINT pk_entity_registry PRIMARY KEY (entity_code),
    CONSTRAINT fk_entity_registry_tier
        FOREIGN KEY (tier_code) REFERENCES weight_tier (tier_code),
    CONSTRAINT ck_entity_registry_positive
        CHECK (base_weight > 0 AND max_weight > 0),
    CONSTRAINT ck_entity_registry_base_le_max
        CHECK (base_weight <= max_weight)
);

CREATE INDEX IF NOT EXISTS ix_entity_registry_tier
    ON entity_registry (tier_code);
