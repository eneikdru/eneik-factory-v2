-- Tiered weight model for entities and patterns.
-- Tier semantics: T1 base 1.0 / hard ceiling 1.5; T2 base 2.5 / ceiling 4.0; T3 base 5.0 / ceiling 8.0.
-- Integrity is enforced at the storage layer so no application path can persist an invalid weight.

CREATE TABLE entity_weight (
    entity_id        VARCHAR(64)   NOT NULL,
    tier             VARCHAR(2)    NOT NULL,
    base_weight      DECIMAL(6, 3) NOT NULL,
    max_weight       DECIMAL(6, 3) NOT NULL,
    effective_weight DECIMAL(6, 3) NOT NULL,
    updated_at       TIMESTAMP     NOT NULL,
    CONSTRAINT pk_entity_weight PRIMARY KEY (entity_id),
    CONSTRAINT ck_entity_weight_tier CHECK (tier IN ('T1', 'T2', 'T3')),
    CONSTRAINT ck_entity_weight_base_le_max CHECK (base_weight <= max_weight),
    CONSTRAINT ck_entity_weight_effective_le_max CHECK (effective_weight <= max_weight),
    CONSTRAINT ck_entity_weight_effective_ge_zero CHECK (effective_weight >= 0),
    CONSTRAINT ck_entity_weight_t1_ceiling CHECK (tier <> 'T1' OR max_weight <= 1.5)
);

-- Append-only history: a recomputation inserts the new value here and updates entity_weight,
-- so the previous effective weight is never silently lost.
CREATE TABLE entity_weight_history (
    history_id       BIGINT        NOT NULL AUTO_INCREMENT,
    entity_id        VARCHAR(64)   NOT NULL,
    tier             VARCHAR(2)    NOT NULL,
    base_weight      DECIMAL(6, 3) NOT NULL,
    max_weight       DECIMAL(6, 3) NOT NULL,
    effective_weight DECIMAL(6, 3) NOT NULL,
    recorded_at      TIMESTAMP     NOT NULL,
    CONSTRAINT pk_entity_weight_history PRIMARY KEY (history_id),
    CONSTRAINT fk_entity_weight_history_entity FOREIGN KEY (entity_id)
        REFERENCES entity_weight (entity_id),
    CONSTRAINT ck_entity_weight_history_tier CHECK (tier IN ('T1', 'T2', 'T3')),
    CONSTRAINT ck_entity_weight_history_base_le_max CHECK (base_weight <= max_weight),
    CONSTRAINT ck_entity_weight_history_effective_le_max CHECK (effective_weight <= max_weight),
    CONSTRAINT ck_entity_weight_history_t1_ceiling CHECK (tier <> 'T1' OR max_weight <= 1.5)
);

CREATE INDEX ix_entity_weight_history_entity_recorded
    ON entity_weight_history (entity_id, recorded_at);
