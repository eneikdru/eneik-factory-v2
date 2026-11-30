-- Tiered weight metadata model: single source of truth for tier weights.
-- T3 (base 5.0, max 8.0) >> T2 (base 2.5, max 4.0) >> T1 (base 1.0, max 1.5).
-- The numeric constants live here and nowhere else in the schema.

CREATE TABLE IF NOT EXISTS weight_tier (
    tier_code   VARCHAR(2)   NOT NULL,
    base_weight NUMERIC(4, 2) NOT NULL,
    max_weight  NUMERIC(4, 2) NOT NULL,
    CONSTRAINT pk_weight_tier PRIMARY KEY (tier_code),
    CONSTRAINT ck_weight_tier_code CHECK (tier_code IN ('T1', 'T2', 'T3')),
    CONSTRAINT ck_weight_tier_base_positive CHECK (base_weight > 0),
    CONSTRAINT ck_weight_tier_max_ge_base CHECK (max_weight >= base_weight),
    -- Pinned tier values: a configuration contradicting these fails at write time.
    CONSTRAINT ck_weight_tier_pinned_values CHECK (
        (tier_code = 'T3' AND base_weight = 5.00 AND max_weight = 8.00)
        OR (tier_code = 'T2' AND base_weight = 2.50 AND max_weight = 4.00)
        OR (tier_code = 'T1' AND base_weight = 1.00 AND max_weight = 1.50)
    )
);

INSERT INTO weight_tier (tier_code, base_weight, max_weight) VALUES
    ('T3', 5.00, 8.00),
    ('T2', 2.50, 4.00),
    ('T1', 1.00, 1.50)
ON CONFLICT (tier_code) DO NOTHING;

CREATE TABLE IF NOT EXISTS weighted_entity (
    entity_code VARCHAR(128)  NOT NULL,
    tier_code   VARCHAR(2)    NOT NULL,
    base_weight NUMERIC(4, 2) NOT NULL,
    max_weight  NUMERIC(4, 2) NOT NULL,
    CONSTRAINT pk_weighted_entity PRIMARY KEY (entity_code),
    CONSTRAINT fk_weighted_entity_tier
        FOREIGN KEY (tier_code) REFERENCES weight_tier (tier_code),
    CONSTRAINT ck_weighted_entity_base_positive CHECK (base_weight > 0),
    CONSTRAINT ck_weighted_entity_max_ge_base CHECK (max_weight >= base_weight),
    -- An entity may never claim a ceiling above its own tier's ceiling.
    CONSTRAINT ck_weighted_entity_within_tier_ceiling CHECK (
        max_weight <= (SELECT max_weight FROM weight_tier WHERE tier_code = weighted_entity.tier_code)
    )
);

CREATE INDEX IF NOT EXISTS ix_weighted_entity_tier
    ON weighted_entity (tier_code);
