-- Ontology coded entity registry.
-- Stores ENT-xxx codes bound to SLOT-xx. Real names are never persisted:
-- every coded column is constrained to the code grammar, so free text
-- cannot be stored even by accident.

CREATE TABLE IF NOT EXISTS ontology_slot (
    slot_code   VARCHAR(16)  NOT NULL,
    ordinal     INTEGER      NOT NULL,
    CONSTRAINT pk_ontology_slot PRIMARY KEY (slot_code),
    CONSTRAINT ck_ontology_slot_code CHECK (slot_code ~ '^SLOT-(0[0-9]|1[0-2])$'),
    CONSTRAINT uq_ontology_slot_ordinal UNIQUE (ordinal)
);

CREATE TABLE IF NOT EXISTS ontology_entity (
    entity_code      VARCHAR(16)  NOT NULL,
    slot_code        VARCHAR(16)  NOT NULL,
    tier             VARCHAR(2)   NOT NULL,
    base_weight      NUMERIC(6,3) NOT NULL,
    max_weight       NUMERIC(6,3) NOT NULL,
    source_file      VARCHAR(255) NOT NULL,
    source_ordinal   INTEGER      NOT NULL,
    CONSTRAINT pk_ontology_entity PRIMARY KEY (entity_code),
    CONSTRAINT ck_ontology_entity_code CHECK (entity_code ~ '^ENT-[0-9]{3}$'),
    CONSTRAINT ck_ontology_entity_tier CHECK (tier IN ('T1','T2','T3')),
    CONSTRAINT ck_ontology_entity_weights CHECK (base_weight > 0 AND max_weight >= base_weight),
    CONSTRAINT ck_ontology_entity_t1_ceiling CHECK (tier <> 'T1' OR max_weight <= 1.5),
    CONSTRAINT ck_ontology_entity_source_ordinal CHECK (source_ordinal >= 0),
    CONSTRAINT fk_ontology_entity_slot FOREIGN KEY (slot_code)
        REFERENCES ontology_slot (slot_code),
    CONSTRAINT uq_ontology_entity_source UNIQUE (source_file, source_ordinal)
);

CREATE INDEX IF NOT EXISTS ix_ontology_entity_slot
    ON ontology_entity (slot_code, entity_code);

INSERT INTO ontology_slot (slot_code, ordinal) VALUES
    ('SLOT-00', 0),
    ('SLOT-01', 1),
    ('SLOT-02', 2),
    ('SLOT-03', 3),
    ('SLOT-04', 4),
    ('SLOT-05', 5),
    ('SLOT-06', 6),
    ('SLOT-07', 7),
    ('SLOT-08', 8),
    ('SLOT-09', 9),
    ('SLOT-10', 10),
    ('SLOT-11', 11),
    ('SLOT-12', 12)
ON CONFLICT (slot_code) DO NOTHING;
