-- Ontology entity registry: coded entities only.
-- Invariant: no real name is ever persisted. There is deliberately no free-text
-- column in this schema; an entity is identified solely by its ENT-xxx code and
-- bound to exactly one SLOT-xx.

CREATE TABLE ontology_entity (
    code        VARCHAR(16)  NOT NULL,
    slot        VARCHAR(16)  NOT NULL,
    tier        VARCHAR(8)   NOT NULL,
    base_weight NUMERIC(6, 3) NOT NULL,
    max_weight  NUMERIC(6, 3) NOT NULL,
    CONSTRAINT pk_ontology_entity PRIMARY KEY (code),
    CONSTRAINT uq_ontology_entity_code UNIQUE (code),
    CONSTRAINT ck_ontology_entity_code_format
        CHECK (code ~ '^ENT-[0-9]{3}$'),
    CONSTRAINT ck_ontology_entity_slot_format
        CHECK (slot ~ '^SLOT-(0[0-9]|1[0-2])$'),
    CONSTRAINT ck_ontology_entity_tier
        CHECK (tier IN ('T1', 'T2', 'T3')),
    CONSTRAINT ck_ontology_entity_base_weight_positive
        CHECK (base_weight > 0),
    CONSTRAINT ck_ontology_entity_max_weight_positive
        CHECK (max_weight > 0),
    CONSTRAINT ck_ontology_entity_max_weight_not_below_base
        CHECK (max_weight >= base_weight),
    CONSTRAINT ck_ontology_entity_t1_hard_ceiling
        CHECK (tier <> 'T1' OR max_weight <= 1.5)
);

-- Deterministic slot lookup: members of a slot are returned by code in stable
-- order without an application-side sort.
CREATE INDEX ix_ontology_entity_slot_code
    ON ontology_entity (slot, code);
