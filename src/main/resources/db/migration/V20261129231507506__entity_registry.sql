CREATE TABLE IF NOT EXISTS entity_registry (
    code VARCHAR(32) PRIMARY KEY,
    slot VARCHAR(64) NOT NULL,
    tier VARCHAR(8) NOT NULL,
    base_weight DOUBLE PRECISION NOT NULL,
    max_weight DOUBLE PRECISION NOT NULL
);

CREATE INDEX IF NOT EXISTS idx_entity_registry_slot ON entity_registry (slot);
