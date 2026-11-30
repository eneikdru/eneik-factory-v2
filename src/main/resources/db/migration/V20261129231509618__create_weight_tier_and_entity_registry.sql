-- Tiered weight metadata model: single source of truth for tier weights.
-- Reserved orchestrator version V20261129231509618 (unique by construction).
-- Idempotent: safe to re-apply; no destructive statements.

CREATE TABLE IF NOT EXISTS weight_tier (
    tier_code   VARCHAR(2)   NOT NULL,
    base_weight NUMERIC(4,2) NOT NULL,
    max_weight  NUMERIC(4,2) NOT NULL,
    CONSTRAINT pk_weight_tier PRIMARY KEY (tier_code),
    CONSTRAINT ck_weight_tier_code CHECK (tier_code IN ('T1', 'T2', 'T3')),
    CONSTRAINT ck_weight_tier_bounds CHECK (base_weight > 0 AND base_weight <= max_weight)
);

-- Canonical tier table. Any configuration contradicting these values fails
-- validation at startup (see WeightModelLoader / TierWeightTable).
INSERT INTO weight_tier (tier_code, base_weight, max_weight)
VALUES
    ('T1', 1.00, 1.50),
    ('T2', 2.50, 4.00),
    ('T3', 5.00, 8.00)
ON CONFLICT (tier_code) DO NOTHING;

CREATE TABLE IF NOT EXISTS weighted_entity (
    entity_code VARCHAR(128)  NOT NULL,
    tier_code   VARCHAR(2)    NOT NULL,
    base_weight NUMERIC(4,2)  NOT NULL,
    max_weight  NUMERIC(4,2)  NOT NULL,
    CONSTRAINT pk_weighted_entity PRIMARY KEY (entity_code),
    CONSTRAINT fk_weighted_entity_tier FOREIGN KEY (tier_code)
        REFERENCES weight_tier (tier_code),
    CONSTRAINT ck_weighted_entity_bounds CHECK (base_weight > 0 AND base_weight <= max_weight)
);

CREATE INDEX IF NOT EXISTS ix_weighted_entity_tier
    ON weighted_entity (tier_code);
