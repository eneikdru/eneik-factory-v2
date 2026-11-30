-- Ontology entity registry: coded entity storage for ONTOLOGY_ENTITIES.json ingestion.
-- Invariant: only codes are persisted. There is deliberately no column capable of
-- holding a real entity name, so a name leak is unrepresentable at the storage layer.

CREATE TABLE ontology_entity (
    entity_code   VARCHAR(16)  NOT NULL,
    slot_code     VARCHAR(16)  NOT NULL,
    base_weight   NUMERIC(6, 3) NOT NULL,
    max_weight    NUMERIC(6, 3) NOT NULL,
    tier          VARCHAR(2)   NOT NULL,
    ordinal       INTEGER      NOT NULL,
    CONSTRAINT pk_ontology_entity PRIMARY KEY (entity_code),
    CONSTRAINT uq_ontology_entity_code UNIQUE (entity_code),
    CONSTRAINT ck_ontology_entity_code_shape
        CHECK (entity_code ~ '^ENT-[0-9]{3}$'),
    CONSTRAINT ck_ontology_entity_slot_shape
        CHECK (slot_code ~ '^SLOT-[0-9]{2}$'),
    CONSTRAINT ck_ontology_entity_tier
        CHECK (tier IN ('T1', 'T2', 'T3')),
    CONSTRAINT ck_ontology_entity_weights
        CHECK (base_weight > 0 AND max_weight >= base_weight),
    CONSTRAINT ck_ontology_entity_ordinal
        CHECK (ordinal >= 0)
);

CREATE INDEX ix_ontology_entity_slot_ordinal
    ON ontology_entity (slot_code, ordinal, entity_code);
