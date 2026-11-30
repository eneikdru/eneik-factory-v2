-- Ontology entity registry: coded-only storage for ONTOLOGY_ENTITIES.json ingestion.
-- Invariant: no real entity name is ever persisted; only ENT-xxx codes bound to SLOT-xx.
-- Idempotent ingestion is guaranteed by UNIQUE(entity_code); re-running ingestion
-- on the same catalogue must leave registry state identical (no duplicate rows).

CREATE TABLE IF NOT EXISTS ontology_entity (
    entity_code      VARCHAR(16)  NOT NULL,
    slot_code        VARCHAR(16)  NOT NULL,
    tier             VARCHAR(2)   NOT NULL,
    base_weight      NUMERIC(6,3) NOT NULL,
    max_weight       NUMERIC(6,3) NOT NULL,
    ordinal          INTEGER      NOT NULL,
    CONSTRAINT pk_ontology_entity PRIMARY KEY (entity_code),
    CONSTRAINT uq_ontology_entity_code UNIQUE (entity_code),
    CONSTRAINT ck_ontology_entity_code_format
        CHECK (entity_code ~ '^ENT-[0-9]{3}$'),
    CONSTRAINT ck_ontology_entity_slot_format
        CHECK (slot_code ~ '^SLOT-(0[0-9]|1[0-2])$'),
    CONSTRAINT ck_ontology_entity_tier
        CHECK (tier IN ('T1', 'T2', 'T3')),
    CONSTRAINT ck_ontology_entity_base_weight
        CHECK (base_weight > 0),
    CONSTRAINT ck_ontology_entity_max_weight
        CHECK (max_weight >= base_weight),
    CONSTRAINT ck_ontology_entity_t1_ceiling
        CHECK (tier <> 'T1' OR max_weight <= 1.5),
    CONSTRAINT ck_ontology_entity_ordinal
        CHECK (ordinal >= 0)
);

-- Deterministic slot lookup: members of a slot are returned by code in stable order.
CREATE INDEX IF NOT EXISTS ix_ontology_entity_slot_ordinal
    ON ontology_entity (slot_code, ordinal, entity_code);

-- Ingestion bookkeeping: one row per successfully ingested catalogue file,
-- keyed by content digest so a repeated run on the same file is a no-op.
CREATE TABLE IF NOT EXISTS ontology_ingestion_run (
    catalogue_digest VARCHAR(64)  NOT NULL,
    entity_count     INTEGER      NOT NULL,
    ingested_at      TIMESTAMPTZ  NOT NULL DEFAULT now(),
    CONSTRAINT pk_ontology_ingestion_run PRIMARY KEY (catalogue_digest),
    CONSTRAINT ck_ontology_ingestion_run_count
        CHECK (entity_count >= 0)
);
