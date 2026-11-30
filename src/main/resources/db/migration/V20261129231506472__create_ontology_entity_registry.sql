-- Ontology entity registry: code-bound storage for ONTOLOGY_ENTITIES.json ingestion.
-- Invariant: only ENT-xxx codes and SLOT-xx bindings are persisted; no real entity name
-- ever reaches this table (Frege: storage format must not carry the interpreted sense).

CREATE TABLE IF NOT EXISTS ontology_entity_registry (
    code            VARCHAR(16)  NOT NULL,
    slot_code       VARCHAR(16)  NOT NULL,
    tier            VARCHAR(8)   NOT NULL,
    base_weight     NUMERIC(6,3) NOT NULL,
    max_weight      NUMERIC(6,3) NOT NULL,
    catalogue_hash  VARCHAR(64)  NOT NULL,
    ingested_at     TIMESTAMPTZ  NOT NULL DEFAULT now(),
    CONSTRAINT pk_ontology_entity_registry PRIMARY KEY (code),
    CONSTRAINT ck_ontology_entity_code_format CHECK (code ~ '^ENT-[0-9]{3}$'),
    CONSTRAINT ck_ontology_slot_code_format CHECK (slot_code ~ '^SLOT-(0[0-9]|1[0-2])$'),
    CONSTRAINT ck_ontology_tier_value CHECK (tier IN ('T1', 'T2', 'T3')),
    CONSTRAINT ck_ontology_weight_bounds CHECK (
        base_weight > 0 AND max_weight > 0 AND base_weight <= max_weight
    )
);

CREATE INDEX IF NOT EXISTS ix_ontology_entity_registry_slot
    ON ontology_entity_registry (slot_code, code);

COMMENT ON TABLE ontology_entity_registry IS
    'Code-only registry of ontology entities; real names are never persisted here.';
COMMENT ON COLUMN ontology_entity_registry.catalogue_hash IS
    'SHA-256 of the ingested catalogue file, used to detect drift between runs.';
