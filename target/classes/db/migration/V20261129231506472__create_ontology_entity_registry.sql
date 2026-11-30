-- Ontology entity registry: coded identity only (ENT-xxx bound to SLOT-xx).
-- No real names, no free text: every column is a constrained code or a numeric weight.
CREATE TABLE ontology_entity_registry (
    entity_code      VARCHAR(16)  NOT NULL,
    slot_code        VARCHAR(16)  NOT NULL,
    base_weight      NUMERIC(6,3) NOT NULL,
    max_weight       NUMERIC(6,3) NOT NULL,
    tier             VARCHAR(2)   NOT NULL,
    CONSTRAINT pk_ontology_entity_registry PRIMARY KEY (entity_code),
    CONSTRAINT ck_ontology_entity_registry_entity_code
        CHECK (entity_code ~ '^ENT-[0-9]{3}$'),
    CONSTRAINT ck_ontology_entity_registry_slot_code
        CHECK (slot_code ~ '^SLOT-[0-9]{2}$'),
    CONSTRAINT ck_ontology_entity_registry_tier
        CHECK (tier IN ('T1', 'T2', 'T3')),
    CONSTRAINT ck_ontology_entity_registry_weights
        CHECK (base_weight > 0 AND max_weight >= base_weight),
    CONSTRAINT ck_ontology_entity_registry_t1_ceiling
        CHECK (tier <> 'T1' OR max_weight <= 1.5)
);

CREATE INDEX ix_ontology_entity_registry_slot
    ON ontology_entity_registry (slot_code, entity_code);
