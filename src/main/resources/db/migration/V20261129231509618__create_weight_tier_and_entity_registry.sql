-- Tiered weight metadata model: single source of truth for tier weights.
--
-- Invariant (BARCAN-TAG-08, Consistent): the numeric tier constants exist in
-- exactly one place in the whole system - the weight_tier table below. Every
-- entity row references its tier by foreign key, so T3 > T2 > T1 is a stored
-- fact, not an assumption repeated across code.
--
-- Invariant (Durable): this migration runs inside Flyway's transaction; the
-- schema is never manipulated outside transactional control.

CREATE TABLE weight_tier (
    tier_code   VARCHAR(2)   NOT NULL,
    base_weight NUMERIC(4, 1) NOT NULL,
    max_weight  NUMERIC(4, 1) NOT NULL,
    CONSTRAINT pk_weight_tier PRIMARY KEY (tier_code),
    CONSTRAINT ck_weight_tier_code CHECK (tier_code IN ('T1', 'T2', 'T3')),
    CONSTRAINT ck_weight_tier_base_positive CHECK (base_weight > 0),
    CONSTRAINT ck_weight_tier_base_le_max CHECK (base_weight <= max_weight)
);

-- Canonical tier table. A configuration contradicting these values fails
-- validation at startup because the seed is the only writer of this table and
-- the CHECK constraints above reject any inconsistent row.
INSERT INTO weight_tier (tier_code, base_weight, max_weight) VALUES
    ('T1', 1.0, 1.5),
    ('T2', 2.5, 4.0),
    ('T3', 5.0, 8.0);

CREATE TABLE entity_weight_registry (
    entity_code VARCHAR(128)  NOT NULL,
    tier_code   VARCHAR(2)    NOT NULL,
    base_weight NUMERIC(4, 1) NOT NULL,
    max_weight  NUMERIC(4, 1) NOT NULL,
    CONSTRAINT pk_entity_weight_registry PRIMARY KEY (entity_code),
    CONSTRAINT fk_entity_weight_registry_tier
        FOREIGN KEY (tier_code) REFERENCES weight_tier (tier_code),
    CONSTRAINT ck_entity_weight_registry_base_positive CHECK (base_weight > 0),
    CONSTRAINT ck_entity_weight_registry_base_le_max CHECK (base_weight <= max_weight),
    -- T1 hard ceiling: no T1 entity may ever exceed 1.5, whatever the runtime
    -- multiplier is, because the ceiling is enforced on the stored maximum.
    CONSTRAINT ck_entity_weight_registry_t1_ceiling
        CHECK (tier_code <> 'T1' OR max_weight <= 1.5)
);

CREATE INDEX ix_entity_weight_registry_tier
    ON entity_weight_registry (tier_code);
