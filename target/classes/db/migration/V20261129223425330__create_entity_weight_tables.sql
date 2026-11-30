-- Tiered weight model: current state + append-only history.
-- Tier ceilings are enforced at the storage layer so a ranking decision can
-- always be reproduced from persisted state (BARCAN-TAG-08).

CREATE TABLE entity_weight (
    entity_id       VARCHAR(64)   NOT NULL,
    tier            VARCHAR(2)    NOT NULL,
    base_weight     NUMERIC(6, 3) NOT NULL,
    max_weight      NUMERIC(6, 3) NOT NULL,
    effective_weight NUMERIC(6, 3) NOT NULL,
    updated_at      TIMESTAMP WITH TIME ZONE NOT NULL,
    CONSTRAINT pk_entity_weight PRIMARY KEY (entity_id),
    CONSTRAINT ck_entity_weight_tier CHECK (tier IN ('T1', 'T2', 'T3')),
    CONSTRAINT ck_entity_weight_base_le_max CHECK (base_weight <= max_weight),
    CONSTRAINT ck_entity_weight_effective_le_max CHECK (effective_weight <= max_weight),
    CONSTRAINT ck_entity_weight_base_positive CHECK (base_weight > 0),
    CONSTRAINT ck_entity_weight_tier_ceiling CHECK (
        (tier = 'T1' AND max_weight <= 1.5)
        OR (tier = 'T2' AND max_weight <= 4.0)
        OR (tier = 'T3' AND max_weight <= 8.0)
    )
);

CREATE TABLE entity_weight_history (
    history_id      BIGINT        NOT NULL AUTO_INCREMENT,
    entity_id       VARCHAR(64)   NOT NULL,
    tier            VARCHAR(2)    NOT NULL,
    base_weight     NUMERIC(6, 3) NOT NULL,
    max_weight      NUMERIC(6, 3) NOT NULL,
    effective_weight NUMERIC(6, 3) NOT NULL,
    recorded_at     TIMESTAMP WITH TIME ZONE NOT NULL,
    CONSTRAINT pk_entity_weight_history PRIMARY KEY (history_id),
    CONSTRAINT fk_entity_weight_history_entity FOREIGN KEY (entity_id)
        REFERENCES entity_weight (entity_id),
    CONSTRAINT ck_entity_weight_history_tier CHECK (tier IN ('T1', 'T2', 'T3'))
);

CREATE INDEX ix_entity_weight_history_entity_recorded
    ON entity_weight_history (entity_id, recorded_at);
