-- Ontology entity registry: coded entities (ENT-xxx) bound to slots (SLOT-xx).
-- Codes only. No real names are ever persisted in this schema.

CREATE TABLE IF NOT EXISTS ontology_entity_registry (
    entity_code   VARCHAR(16)  NOT NULL,
    slot_code     VARCHAR(16)  NOT NULL,
    tier          VARCHAR(8)   NOT NULL,
    base_weight   NUMERIC(6,3) NOT NULL,
    max_weight    NUMERIC(6,3) NOT NULL,
    ingested_at   TIMESTAMPTZ  NOT NULL DEFAULT now(),
    CONSTRAINT pk_ontology_entity_registry PRIMARY KEY (entity_code),
    CONSTRAINT ck_ontology_entity_registry_entity_code
        CHECK (entity_code ~ '^ENT-[0-9]{3}$'),
    CONSTRAINT ck_ontology_entity_registry_slot_code
        CHECK (slot_code ~ '^SLOT-[0-9]{2}$'),
    CONSTRAINT ck_ontology_entity_registry_tier
        CHECK (tier IN ('T1', 'T2', 'T3')),
    CONSTRAINT ck_ontology_entity_registry_weights
        CHECK (base_weight > 0 AND max_weight >= base_weight)
);

CREATE INDEX IF NOT EXISTS ix_ontology_entity_registry_slot_code
    ON ontology_entity_registry (slot_code, entity_code);
