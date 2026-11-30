-- Ontology entity registry: coded-only storage for ONTOLOGY_ENTITIES.json ingestion.
-- Invariant: only ENT-xxx codes and SLOT-xx slot codes are persisted; no real name
-- is ever stored here. Free text in a coded field is rejected by CHECK constraints
-- (Russell type discipline: mixed types are physically unrepresentable).

CREATE TABLE ontology_entity_registry (
    code            VARCHAR(7)   NOT NULL,
    slot_code       VARCHAR(7)   NOT NULL,
    base_weight     NUMERIC(6,3) NOT NULL,
    max_weight      NUMERIC(6,3) NOT NULL,
    catalogue_hash  VARCHAR(64)  NOT NULL,
    ingested_at     TIMESTAMPTZ  NOT NULL DEFAULT now(),
    CONSTRAINT pk_ontology_entity_registry PRIMARY KEY (code),
    CONSTRAINT ck_ontology_entity_registry_code_shape
        CHECK (code ~ '^ENT-[0-9]{3}$'),
    CONSTRAINT ck_ontology_entity_registry_slot_shape
        CHECK (slot_code ~ '^SLOT-[0-9]{2}$'),
    CONSTRAINT ck_ontology_entity_registry_weights
        CHECK (base_weight >= 0 AND max_weight >= base_weight)
);

-- Deterministic slot-scoped lookup order: members of a slot are returned by code.
CREATE INDEX ix_ontology_entity_registry_slot_code
    ON ontology_entity_registry (slot_code, code);

-- Ingestion bookkeeping: one row per catalogue file, keyed by content hash so a
-- repeated ingestion of the same file is a no-op (idempotency invariant).
CREATE TABLE ontology_entity_ingestion (
    catalogue_hash  VARCHAR(64)  NOT NULL,
    entity_count    INTEGER      NOT NULL,
    ingested_at     TIMESTAMPTZ  NOT NULL DEFAULT now(),
    CONSTRAINT pk_ontology_entity_ingestion PRIMARY KEY (catalogue_hash),
    CONSTRAINT ck_ontology_entity_ingestion_count
        CHECK (entity_count >= 0)
);
