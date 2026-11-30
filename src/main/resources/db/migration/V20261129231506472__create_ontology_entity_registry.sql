-- Ontology entity registry: coded-only storage for ONTOLOGY_ENTITIES.json ingestion.
-- Invariant: identity is the ENT-### code alone; no real name is ever persisted.
-- Idempotency: code is the primary key, so re-ingestion is an upsert, never a duplicate.

CREATE TABLE IF NOT EXISTS ontology_entity_registry (
    code             VARCHAR(16)  NOT NULL,
    slot_code        VARCHAR(16)  NOT NULL,
    tier             VARCHAR(8)   NOT NULL,
    base_weight      NUMERIC(6,3) NOT NULL,
    max_weight       NUMERIC(6,3) NOT NULL,
    effective_weight NUMERIC(6,3) NOT NULL,
    CONSTRAINT pk_ontology_entity_registry PRIMARY KEY (code),
    CONSTRAINT ck_ontology_entity_code_format
        CHECK (code ~ '^ENT-[0-9]{3}$'),
    CONSTRAINT ck_ontology_entity_slot_format
        CHECK (slot_code ~ '^SLOT-[0-9]{2}$'),
    CONSTRAINT ck_ontology_entity_tier
        CHECK (tier IN ('T1', 'T2', 'T3')),
    CONSTRAINT ck_ontology_entity_weights_non_negative
        CHECK (base_weight >= 0 AND max_weight >= 0 AND effective_weight >= 0),
    CONSTRAINT ck_ontology_entity_effective_within_max
        CHECK (effective_weight <= max_weight),
    CONSTRAINT ck_ontology_entity_t1_hard_ceiling
        CHECK (tier <> 'T1' OR effective_weight <= 1.5)
);

CREATE INDEX IF NOT EXISTS ix_ontology_entity_registry_slot
    ON ontology_entity_registry (slot_code, code);
