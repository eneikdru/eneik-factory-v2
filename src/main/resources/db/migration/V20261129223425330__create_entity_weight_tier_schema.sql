-- Tiered weight model for entities and patterns.
-- T3: base 5.0, ceiling 8.0 (decisive priority)
-- T2: base 2.5, ceiling 4.0 (transitional layer)
-- T1: base 1.0, hard ceiling 1.5 (classical floor)

CREATE TABLE entity_weight_tier (
    tier_code           VARCHAR(2)   NOT NULL,
    base_weight         NUMERIC(6,3) NOT NULL,
    max_weight          NUMERIC(6,3) NOT NULL,
    description         VARCHAR(255) NOT NULL,
    CONSTRAINT pk_entity_weight_tier PRIMARY KEY (tier_code),
    CONSTRAINT ck_entity_weight_tier_code CHECK (tier_code IN ('T1', 'T2', 'T3')),
    CONSTRAINT ck_entity_weight_tier_base_positive CHECK (base_weight > 0),
    CONSTRAINT ck_entity_weight_tier_base_le_max CHECK (base_weight <= max_weight),
    CONSTRAINT ck_entity_weight_tier_t1_ceiling CHECK (tier_code <> 'T1' OR max_weight <= 1.5),
    CONSTRAINT ck_entity_weight_tier_t2_ceiling CHECK (tier_code <> 'T2' OR max_weight <= 4.0),
    CONSTRAINT ck_entity_weight_tier_t3_ceiling CHECK (tier_code <> 'T3' OR max_weight <= 8.0)
);

INSERT INTO entity_weight_tier (tier_code, base_weight, max_weight, description) VALUES
    ('T1', 1.000, 1.500, 'Classical floor tier'),
    ('T2', 2.500, 4.000, 'Transitional tier'),
    ('T3', 5.000, 8.000, 'Modern decisive tier');

CREATE TABLE entity_weight (
    entity_id           VARCHAR(64)  NOT NULL,
    tier_code           VARCHAR(2)   NOT NULL,
    base_weight         NUMERIC(6,3) NOT NULL,
    max_weight          NUMERIC(6,3) NOT NULL,
    effective_weight    NUMERIC(6,3) NOT NULL,
    recorded_at         TIMESTAMP WITH TIME ZONE NOT NULL,
    CONSTRAINT pk_entity_weight PRIMARY KEY (entity_id),
    CONSTRAINT fk_entity_weight_tier FOREIGN KEY (tier_code)
        REFERENCES entity_weight_tier (tier_code),
    CONSTRAINT ck_entity_weight_base_positive CHECK (base_weight > 0),
    CONSTRAINT ck_entity_weight_base_le_max CHECK (base_weight <= max_weight),
    CONSTRAINT ck_entity_weight_effective_le_max CHECK (effective_weight <= max_weight),
    CONSTRAINT ck_entity_weight_effective_positive CHECK (effective_weight > 0),
    CONSTRAINT ck_entity_weight_t1_ceiling CHECK (tier_code <> 'T1' OR max_weight <= 1.5)
);

CREATE INDEX ix_entity_weight_tier ON entity_weight (tier_code);

-- History table: recomputation appends a new row instead of overwriting the
-- previous effective weight, so any ranking decision stays reproducible.
CREATE TABLE entity_weight_history (
    history_id          BIGINT       NOT NULL,
    entity_id           VARCHAR(64)  NOT NULL,
    tier_code           VARCHAR(2)   NOT NULL,
    base_weight         NUMERIC(6,3) NOT NULL,
    max_weight          NUMERIC(6,3) NOT NULL,
    effective_weight    NUMERIC(6,3) NOT NULL,
    recorded_at         TIMESTAMP WITH TIME ZONE NOT NULL,
    superseded_at       TIMESTAMP WITH TIME ZONE NOT NULL,
    CONSTRAINT pk_entity_weight_history PRIMARY KEY (history_id),
    CONSTRAINT fk_entity_weight_history_entity FOREIGN KEY (entity_id)
        REFERENCES entity_weight (entity_id),
    CONSTRAINT ck_entity_weight_history_base_le_max CHECK (base_weight <= max_weight),
    CONSTRAINT ck_entity_weight_history_effective_le_max CHECK (effective_weight <= max_weight),
    CONSTRAINT ck_entity_weight_history_effective_positive CHECK (effective_weight > 0)
);

CREATE INDEX ix_entity_weight_history_entity ON entity_weight_history (entity_id, superseded_at);
