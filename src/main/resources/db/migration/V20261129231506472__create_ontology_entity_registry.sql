-- Ontology entity registry: coded identifiers only.
-- Invariant (BARCAN-TAG-08): no column in this schema can hold a real entity name.
-- Every row is an ENT-xxx code bound to exactly one SLOT-xx code.

CREATE TABLE IF NOT EXISTS ontology_entity_registry (
    entity_code      VARCHAR(16)  NOT NULL,
    slot_code        VARCHAR(16)  NOT NULL,
    base_weight      NUMERIC(6,3) NOT NULL,
    max_weight       NUMERIC(6,3) NOT NULL,
    catalogue_digest VARCHAR(64)  NOT NULL,
    ingested_at      TIMESTAMPTZ  NOT NULL DEFAULT now(),
    CONSTRAINT pk_ontology_entity_registry PRIMARY KEY (entity_code),
    CONSTRAINT ck_ontology_entity_code_format
        CHECK (entity_code ~ '^ENT-[0-9]{3}$'),
    CONSTRAINT ck_ontology_slot_code_format
        CHECK (slot_code ~ '^SLOT-[0-9]{2}$'),
    CONSTRAINT ck_ontology_slot_code_range
        CHECK (slot_code >= 'SLOT-00' AND slot_code <= 'SLOT-12'),
    CONSTRAINT ck_ontology_base_weight_positive
        CHECK (base_weight > 0),
    CONSTRAINT ck_ontology_max_weight_not_below_base
        CHECK (max_weight >= base_weight)
);

-- Deterministic slot lookups: members of a slot are returned by code in stable order.
CREATE INDEX IF NOT EXISTS ix_ontology_entity_registry_slot_code
    ON ontology_entity_registry (slot_code, entity_code);

-- Ingestion bookkeeping: one row per successful catalogue ingestion run.
-- The digest makes re-ingestion of an identical file a no-op at the bookkeeping level.
CREATE TABLE IF NOT EXISTS ontology_ingestion_run (
    catalogue_digest VARCHAR(64) NOT NULL,
    entity_count     INTEGER     NOT NULL,
    ingested_at      TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT pk_ontology_ingestion_run PRIMARY KEY (catalogue_digest),
    CONSTRAINT ck_ontology_ingestion_run_count_non_negative
        CHECK (entity_count >= 0)
);
