-- Ontology entity registry: code-only storage for ENT-xxx entities bound to SLOT-xx.
-- No real entity name is ever persisted; only codes and numeric weights.

CREATE TABLE IF NOT EXISTS ontology_entity (
    entity_code      VARCHAR(16)  NOT NULL,
    slot_code        VARCHAR(16)  NOT NULL,
    tier             VARCHAR(8)   NOT NULL,
    base_weight      NUMERIC(6, 3) NOT NULL,
    max_weight       NUMERIC(6, 3) NOT NULL,
    ordinal          INTEGER      NOT NULL,
    CONSTRAINT pk_ontology_entity PRIMARY KEY (entity_code),
    CONSTRAINT uq_ontology_entity_code UNIQUE (entity_code),
    CONSTRAINT ck_ontology_entity_code_format CHECK (entity_code ~ '^ENT-[0-9]{3}$'),
    CONSTRAINT ck_ontology_entity_slot_format CHECK (slot_code ~ '^SLOT-(0[0-9]|1[0-2])$'),
    CONSTRAINT ck_ontology_entity_tier CHECK (tier IN ('T1', 'T2', 'T3')),
    CONSTRAINT ck_ontology_entity_weights CHECK (
        base_weight > 0 AND max_weight > 0 AND base_weight <= max_weight
    ),
    CONSTRAINT ck_ontology_entity_ordinal CHECK (ordinal >= 0)
);

CREATE INDEX IF NOT EXISTS ix_ontology_entity_slot_ordinal
    ON ontology_entity (slot_code, ordinal, entity_code);

CREATE TABLE IF NOT EXISTS ontology_slot_membership (
    slot_code   VARCHAR(16) NOT NULL,
    entity_code VARCHAR(16) NOT NULL,
    ordinal     INTEGER     NOT NULL,
    CONSTRAINT pk_ontology_slot_membership PRIMARY KEY (slot_code, entity_code),
    CONSTRAINT uq_ontology_slot_membership_ordinal UNIQUE (slot_code, ordinal),
    CONSTRAINT fk_ontology_slot_membership_entity
        FOREIGN KEY (entity_code) REFERENCES ontology_entity (entity_code) ON DELETE CASCADE,
    CONSTRAINT ck_ontology_slot_membership_slot_format CHECK (slot_code ~ '^SLOT-(0[0-9]|1[0-2])$'),
    CONSTRAINT ck_ontology_slot_membership_ordinal CHECK (ordinal >= 0)
);

CREATE INDEX IF NOT EXISTS ix_ontology_slot_membership_entity
    ON ontology_slot_membership (entity_code);
