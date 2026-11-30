-- Tiered weight metadata model: single source of truth for tier weights.
-- Reserved Flyway version V20261129231509618 (orchestrator-assigned, unique by construction).
-- Rollback: U20261129231509618__drop_weight_tier_and_entity_registry.sql

CREATE TABLE IF NOT EXISTS weight_tier (
    tier_code   VARCHAR(2)   NOT NULL,
    base_weight NUMERIC(4, 2) NOT NULL,
    max_weight  NUMERIC(4, 2) NOT NULL,
    CONSTRAINT pk_weight_tier PRIMARY KEY (tier_code),
    CONSTRAINT ck_weight_tier_code CHECK (tier_code IN ('T1', 'T2', 'T3')),
    CONSTRAINT ck_weight_tier_positive CHECK (base_weight > 0 AND max_weight > 0),
    CONSTRAINT ck_weight_tier_base_le_max CHECK (base_weight <= max_weight),
    -- Hard ceiling: T1 can never exceed 1.5 under any runtime multiplier.
    CONSTRAINT ck_weight_tier_t1_ceiling CHECK (tier_code <> 'T1' OR max_weight <= 1.5)
);

-- The tier constants appear here and nowhere else in the schema.
INSERT INTO weight_tier (tier_code, base_weight, max_weight)
VALUES ('T1', 1.0, 1.5),
       ('T2', 2.5, 4.0),
       ('T3', 5.0, 8.0)
ON CONFLICT (tier_code) DO NOTHING;

CREATE TABLE IF NOT EXISTS entity_registry (
    entity_code VARCHAR(128) NOT NULL,
    tier_code   VARCHAR(2)   NOT NULL,
    base_weight NUMERIC(4, 2) NOT NULL,
    max_weight  NUMERIC(4, 2) NOT NULL,
    CONSTRAINT pk_entity_registry PRIMARY KEY (entity_code),
    CONSTRAINT fk_entity_registry_tier FOREIGN KEY (tier_code)
        REFERENCES weight_tier (tier_code),
    CONSTRAINT ck_entity_registry_positive CHECK (base_weight > 0 AND max_weight > 0),
    CONSTRAINT ck_entity_registry_base_le_max CHECK (base_weight <= max_weight)
);

CREATE INDEX IF NOT EXISTS ix_entity_registry_tier
    ON entity_registry (tier_code);
