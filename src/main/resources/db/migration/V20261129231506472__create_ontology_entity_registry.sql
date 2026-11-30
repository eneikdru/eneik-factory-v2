-- Ontology entity registry: coded-only storage for ONTOLOGY_ENTITIES.json ingestion.
-- Invariant: no real name is ever persisted; only ENT-xxx codes bound to SLOT-xx.
-- Idempotent by construction: entity_code is the natural primary key.

CREATE TABLE IF NOT EXISTS ontology_entity_registry (
    entity_code      VARCHAR(16)  NOT NULL,
    slot_code        VARCHAR(16)  NOT NULL,
    tier             VARCHAR(8)   NOT NULL,
    base_weight      NUMERIC(6,3) NOT NULL,
    max_weight       NUMERIC(6,3) NOT NULL,
    catalogue_digest VARCHAR(64)  NOT NULL,
    ingested_at      TIMESTAMPTZ  NOT NULL DEFAULT now(),
    CONSTRAINT pk_ontology_entity_registry PRIMARY KEY (entity_code),
    CONSTRAINT ck_ontology_entity_code_format
        CHECK (entity_code ~ '^ENT-[0-9]{3}$'),
    CONSTRAINT ck_ontology_slot_code_format
        CHECK (slot_code ~ '^SLOT-(0[0-9]|1[0-2])$'),
    CONSTRAINT ck_ontology_tier_domain
        CHECK (tier IN ('T1', 'T2', 'T3')),
    CONSTRAINT ck_ontology_weights_positive
        CHECK (base_weight > 0 AND max_weight > 0),
    CONSTRAINT ck_ontology_weights_ordered
        CHECK (max_weight >= base_weight),
    CONSTRAINT ck_ontology_t1_hard_ceiling
        CHECK (tier <> 'T1' OR max_weight <= 1.5)
);

CREATE INDEX IF NOT EXISTS ix_ontology_entity_registry_slot
    ON ontology_entity_registry (slot_code, entity_code);

COMMENT ON TABLE ontology_entity_registry IS
    'Coded ontology entities ingested from ONTOLOGY_ENTITIES.json; codes only, never real names.';
COMMENT ON COLUMN ontology_entity_registry.catalogue_digest IS
    'SHA-256 of the ingested catalogue file, used to detect drift between runs.';
