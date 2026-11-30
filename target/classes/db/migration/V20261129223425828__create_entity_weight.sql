-- Operator weight read model: one row per entity with its stored base weight.
-- The effective weight is derived at read time by clamping base_weight to the
-- tier ceiling, so the ceiling is never duplicated into stored state.
CREATE TABLE entity_weight (
    entity_code  VARCHAR(32)  NOT NULL,
    slot_code    VARCHAR(32)  NOT NULL,
    tier_code    VARCHAR(2)   NOT NULL,
    base_weight  NUMERIC(6,2) NOT NULL,
    CONSTRAINT pk_entity_weight PRIMARY KEY (entity_code),
    CONSTRAINT ck_entity_weight_tier CHECK (tier_code IN ('T1', 'T2', 'T3')),
    CONSTRAINT ck_entity_weight_base_positive CHECK (base_weight > 0)
);

CREATE INDEX ix_entity_weight_tier_base
    ON entity_weight (tier_code, base_weight DESC);
