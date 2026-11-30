-- Ontology entity registry: coded entities only (ENT-xxx bound to SLOT-xx).
-- No real names are ever persisted; lookups operate on codes alone.
CREATE TABLE IF NOT EXISTS ontology_entity_registry (
    code VARCHAR(16) PRIMARY KEY,
    slot VARCHAR(16) NOT NULL,
    base_weight NUMERIC(6,3) NOT NULL,
    max_weight NUMERIC(6,3) NOT NULL,
    CONSTRAINT chk_ontology_entity_code CHECK (code ~ '^ENT-[0-9]{3}$'),
    CONSTRAINT chk_ontology_entity_slot CHECK (slot ~ '^SLOT-[0-9]{2}$'),
    CONSTRAINT chk_ontology_entity_weights CHECK (base_weight > 0 AND max_weight >= base_weight)
);

CREATE INDEX IF NOT EXISTS idx_ontology_entity_registry_slot
    ON ontology_entity_registry (slot, code);
