-- Ontology entity registry: coded entities only (ENT-xxx bound to SLOT-xx).
-- No real names are ever persisted; only codes and weights.
-- Idempotent by construction: re-running ingestion must not create duplicates.

CREATE TABLE IF NOT EXISTS ontology_entity_registry (
    entity_code      VARCHAR(16)  NOT NULL,
    slot_code        VARCHAR(16)  NOT NULL,
    tier             VARCHAR(8)   NOT NULL,
    base_weight      NUMERIC(6,3) NOT NULL,
    max_weight       NUMERIC(6,3) NOT NULL,
    catalogue_source VARCHAR(255) NOT NULL,
    ingested_at      TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT pk_ontology_entity_registry PRIMARY KEY (entity_code),
    CONSTRAINT ck_ontology_entity_registry_code
        CHECK (entity_code ~ '^ENT-[0-9]{3}$'),
    CONSTRAINT ck_ontology_entity_registry_slot
        CHECK (slot_code ~ '^SLOT-[0-9]{2}$'),
    CONSTRAINT ck_ontology_entity_registry_tier
        CHECK (tier IN ('T1', 'T2', 'T3')),
    CONSTRAINT ck_ontology_entity_registry_weights
        CHECK (base_weight > 0 AND max_weight >= base_weight)
);

CREATE INDEX IF NOT EXISTS ix_ontology_entity_registry_slot
    ON ontology_entity_registry (slot_code, entity_code);
