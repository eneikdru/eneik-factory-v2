-- Ontology catalogue ingestion: coded entity registry (ENT-xxx bound to SLOT-xx).
-- Codes only. No real names are ever persisted; the leak guard rejects them upstream.
-- Idempotent by construction: entity_code is the natural key, so re-ingesting the
-- same catalogue converges to identical state instead of duplicating rows.

CREATE TABLE ontology_entity (
    entity_code      VARCHAR(16)  NOT NULL,
    slot_code        VARCHAR(16)  NOT NULL,
    tier             VARCHAR(2)   NOT NULL,
    base_weight      NUMERIC(6,3) NOT NULL,
    max_weight       NUMERIC(6,3) NOT NULL,
    catalogue_digest VARCHAR(64)  NOT NULL,
    CONSTRAINT pk_ontology_entity PRIMARY KEY (entity_code),
    CONSTRAINT ck_ontology_entity_code_format
        CHECK (entity_code ~ '^ENT-[0-9]{3}$'),
    CONSTRAINT ck_ontology_entity_slot_format
        CHECK (slot_code ~ '^SLOT-([0-9]|1[0-2])$'),
    CONSTRAINT ck_ontology_entity_tier
        CHECK (tier IN ('T1', 'T2', 'T3')),
    CONSTRAINT ck_ontology_entity_weights_positive
        CHECK (base_weight > 0 AND max_weight > 0),
    CONSTRAINT ck_ontology_entity_weight_ceiling
        CHECK (base_weight <= max_weight),
    CONSTRAINT ck_ontology_entity_t1_hard_ceiling
        CHECK (tier <> 'T1' OR max_weight <= 1.5)
);

-- Deterministic slot lookups: members of a slot are returned by code in stable order.
CREATE INDEX ix_ontology_entity_slot_code
    ON ontology_entity (slot_code, entity_code);

-- Catalogue-level bookkeeping so a re-ingestion of the same file is provably a no-op.
CREATE TABLE ontology_catalogue_ingestion (
    catalogue_digest VARCHAR(64)  NOT NULL,
    entity_count     INTEGER      NOT NULL,
    ingested_at      TIMESTAMPTZ  NOT NULL DEFAULT now(),
    CONSTRAINT pk_ontology_catalogue_ingestion PRIMARY KEY (catalogue_digest),
    CONSTRAINT ck_ontology_catalogue_ingestion_count
        CHECK (entity_count >= 0)
);
