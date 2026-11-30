-- Coded ontology entity registry (EWO-01).
-- Storage holds codes only: ENT-xxx bound to SLOT-xx. No real name column exists
-- by construction, so a real name cannot be persisted even by mistake.

CREATE TABLE IF NOT EXISTS ontology_entity_registry (
    entity_code      VARCHAR(16)  NOT NULL,
    slot_code        VARCHAR(16)  NOT NULL,
    tier             VARCHAR(2)   NOT NULL,
    base_weight      NUMERIC(4,2) NOT NULL,
    max_weight       NUMERIC(4,2) NOT NULL,
    catalogue_digest VARCHAR(64)  NOT NULL,
    ingested_at      TIMESTAMPTZ  NOT NULL DEFAULT now(),

    CONSTRAINT pk_ontology_entity_registry PRIMARY KEY (entity_code),

    -- Coded fields only: ENT-001..ENT-999 and SLOT-00..SLOT-99.
    CONSTRAINT ck_ontology_entity_code_format
        CHECK (entity_code ~ '^ENT-[0-9]{3}$'),
    CONSTRAINT ck_ontology_slot_code_format
        CHECK (slot_code ~ '^SLOT-[0-9]{2}$'),

    CONSTRAINT ck_ontology_tier_domain
        CHECK (tier IN ('T1', 'T2', 'T3')),

    -- Tier ceilings: T1 hard ceiling 1.5, T2 max 4.0, T3 max 8.0.
    CONSTRAINT ck_ontology_tier_weight_ceiling CHECK (
        (tier = 'T1' AND base_weight >= 0 AND max_weight <= 1.5 AND base_weight <= max_weight)
     OR (tier = 'T2' AND base_weight >= 0 AND max_weight <= 4.0 AND base_weight <= max_weight)
     OR (tier = 'T3' AND base_weight >= 0 AND max_weight <= 8.0 AND base_weight <= max_weight)
    ),

    CONSTRAINT ck_ontology_catalogue_digest_format
        CHECK (catalogue_digest ~ '^[0-9a-f]{64}$')
);

-- Deterministic slot lookups: members of a slot are returned by code in stable order.
CREATE INDEX IF NOT EXISTS ix_ontology_entity_registry_slot_code
    ON ontology_entity_registry (slot_code, entity_code);

COMMENT ON TABLE ontology_entity_registry IS
    'Coded ontology registry: ENT-xxx codes bound to SLOT-xx. Codes only; no real names are stored.';
COMMENT ON COLUMN ontology_entity_registry.catalogue_digest IS
    'SHA-256 of the ingested catalogue file, for lineage (foundherentism: origin + coherence).';
