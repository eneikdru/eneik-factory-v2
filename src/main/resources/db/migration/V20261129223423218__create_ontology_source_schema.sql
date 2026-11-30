-- Ontology source schema: anonymised entity + slot registry content.
-- Identifiers are coded (ENT-001..ENT-086, SLOT-00..SLOT-12); no human-readable names.

CREATE TABLE ontology_slot (
    slot_id      VARCHAR(8)  NOT NULL,
    slot_index   SMALLINT    NOT NULL,
    label        VARCHAR(64) NOT NULL,
    CONSTRAINT pk_ontology_slot PRIMARY KEY (slot_id),
    CONSTRAINT uq_ontology_slot_index UNIQUE (slot_index),
    CONSTRAINT ck_ontology_slot_id_format CHECK (slot_id ~ '^SLOT-(0[0-9]|1[0-2])$'),
    CONSTRAINT ck_ontology_slot_index_range CHECK (slot_index BETWEEN 0 AND 12)
);

CREATE TABLE ontology_entity (
    entity_id        VARCHAR(8)   NOT NULL,
    slot_id          VARCHAR(8)   NOT NULL,
    tier             VARCHAR(2)   NOT NULL,
    base_weight      NUMERIC(4,2) NOT NULL,
    max_weight       NUMERIC(4,2) NOT NULL,
    source_lineage   VARCHAR(255) NOT NULL,
    CONSTRAINT pk_ontology_entity PRIMARY KEY (entity_id),
    CONSTRAINT fk_ontology_entity_slot FOREIGN KEY (slot_id)
        REFERENCES ontology_slot (slot_id),
    CONSTRAINT ck_ontology_entity_id_format CHECK (entity_id ~ '^ENT-0[0-8][0-9]$'),
    CONSTRAINT ck_ontology_entity_tier CHECK (tier IN ('T1', 'T2', 'T3')),
    CONSTRAINT ck_ontology_entity_base_weight CHECK (base_weight > 0),
    CONSTRAINT ck_ontology_entity_max_weight CHECK (max_weight >= base_weight),
    CONSTRAINT ck_ontology_entity_tier_ceiling CHECK (
        (tier = 'T1' AND base_weight = 1.0 AND max_weight <= 1.5) OR
        (tier = 'T2' AND base_weight = 2.5 AND max_weight <= 4.0) OR
        (tier = 'T3' AND base_weight = 5.0 AND max_weight <= 8.0)
    )
);

CREATE INDEX ix_ontology_entity_slot ON ontology_entity (slot_id);
CREATE INDEX ix_ontology_entity_tier ON ontology_entity (tier);
