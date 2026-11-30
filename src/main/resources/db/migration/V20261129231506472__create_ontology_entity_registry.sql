-- Ontology entity registry: coded entities (ENT-xxx) bound to slots (SLOT-xx).
-- Invariant: only codes are persisted; no real names, no free text.
-- Idempotent ingestion is guaranteed by the composite primary key on
-- (entity_code, slot_code): a second run of the same catalogue produces
-- identical state and cannot create duplicate rows.

CREATE TABLE IF NOT EXISTS ontology_entity (
    entity_code   VARCHAR(7)  NOT NULL,
    tier          VARCHAR(2)  NOT NULL,
    base_weight   NUMERIC(4, 2) NOT NULL,
    max_weight    NUMERIC(4, 2) NOT NULL,
    CONSTRAINT pk_ontology_entity PRIMARY KEY (entity_code),
    CONSTRAINT ck_ontology_entity_code_format
        CHECK (entity_code ~ '^ENT-[0-9]{3}$'),
    CONSTRAINT ck_ontology_entity_tier
        CHECK (tier IN ('T1', 'T2', 'T3')),
    CONSTRAINT ck_ontology_entity_base_weight_positive
        CHECK (base_weight > 0),
    CONSTRAINT ck_ontology_entity_max_weight_bounds
        CHECK (max_weight >= base_weight)
);

CREATE TABLE IF NOT EXISTS ontology_entity_slot (
    entity_code   VARCHAR(7)  NOT NULL,
    slot_code     VARCHAR(7)  NOT NULL,
    CONSTRAINT pk_ontology_entity_slot
        PRIMARY KEY (entity_code, slot_code),
    CONSTRAINT fk_ontology_entity_slot_entity
        FOREIGN KEY (entity_code)
        REFERENCES ontology_entity (entity_code)
        ON DELETE CASCADE,
    CONSTRAINT ck_ontology_entity_slot_slot_format
        CHECK (slot_code ~ '^SLOT-[0-9]{2}$')
);

CREATE INDEX IF NOT EXISTS ix_ontology_entity_slot_by_slot
    ON ontology_entity_slot (slot_code, entity_code);
