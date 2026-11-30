-- Ontology coded entity registry.
-- Stores ONLY coded identifiers (ENT-xxx) bound to slots (SLOT-xx).
-- Real names are never persisted; the CHECK constraints make free text
-- in a coded field a hard database-level error, not an application convention.

CREATE TABLE IF NOT EXISTS ontology_entity_registry (
    entity_code      VARCHAR(16)  NOT NULL,
    slot_code        VARCHAR(16)  NOT NULL,
    tier             VARCHAR(2)   NOT NULL,
    base_weight      NUMERIC(6,3) NOT NULL,
    max_weight       NUMERIC(6,3) NOT NULL,
    catalogue_digest VARCHAR(64)  NOT NULL,
    ingested_at      TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT pk_ontology_entity_registry PRIMARY KEY (entity_code),
    CONSTRAINT ck_ontology_entity_code_shape
        CHECK (entity_code ~ '^ENT-[0-9]{3}$'),
    CONSTRAINT ck_ontology_slot_code_shape
        CHECK (slot_code ~ '^SLOT-[0-9]{2}$'),
    CONSTRAINT ck_ontology_tier_shape
        CHECK (tier IN ('T1', 'T2', 'T3')),
    CONSTRAINT ck_ontology_weights_non_negative
        CHECK (base_weight >= 0 AND max_weight >= 0),
    CONSTRAINT ck_ontology_weights_ordered
        CHECK (max_weight >= base_weight),
    CONSTRAINT ck_ontology_t1_hard_ceiling
        CHECK (tier <> 'T1' OR max_weight <= 1.5)
);

CREATE INDEX IF NOT EXISTS ix_ontology_entity_registry_slot
    ON ontology_entity_registry (slot_code, entity_code);

COMMENT ON TABLE ontology_entity_registry IS
    'Coded ontology entities: ENT-xxx codes bound to SLOT-xx. No real names stored.';
COMMENT ON COLUMN ontology_entity_registry.entity_code IS
    'Coded entity identifier, shape ENT-NNN. Never a real name.';
COMMENT ON COLUMN ontology_entity_registry.slot_code IS
    'Coded slot identifier, shape SLOT-NN.';
COMMENT ON COLUMN ontology_entity_registry.catalogue_digest IS
    'SHA-256 of the ingested catalogue file, for lineage (Haak foundherentism).';
