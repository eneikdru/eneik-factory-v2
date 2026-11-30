-- Ontology entity registry: code-only storage for ONTOLOGY_ENTITIES.json ingestion.
-- Invariant: no real entity name is ever persisted; only ENT-xxx codes bound to SLOT-xx.
-- Idempotent ingestion is enforced by the UNIQUE constraint on entity_code.

CREATE TABLE ontology_entity_registry (
    entity_code      VARCHAR(16)  NOT NULL,
    slot_code        VARCHAR(16)  NOT NULL,
    tier             VARCHAR(2)   NOT NULL,
    base_weight      NUMERIC(6, 2) NOT NULL,
    max_weight       NUMERIC(6, 2) NOT NULL,
    catalogue_source VARCHAR(255) NOT NULL,
    ingested_at      TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT pk_ontology_entity_registry PRIMARY KEY (entity_code),
    CONSTRAINT uq_ontology_entity_registry_code UNIQUE (entity_code),
    CONSTRAINT ck_ontology_entity_registry_code_format
        CHECK (entity_code ~ '^ENT-[0-9]{3}$'),
    CONSTRAINT ck_ontology_entity_registry_slot_format
        CHECK (slot_code ~ '^SLOT-(0[0-9]|1[0-2])$'),
    CONSTRAINT ck_ontology_entity_registry_tier
        CHECK (tier IN ('T1', 'T2', 'T3')),
    CONSTRAINT ck_ontology_entity_registry_weights
        CHECK (base_weight > 0 AND max_weight >= base_weight),
    CONSTRAINT ck_ontology_entity_registry_t1_ceiling
        CHECK (tier <> 'T1' OR max_weight <= 1.5)
);

CREATE INDEX ix_ontology_entity_registry_slot
    ON ontology_entity_registry (slot_code, entity_code);
