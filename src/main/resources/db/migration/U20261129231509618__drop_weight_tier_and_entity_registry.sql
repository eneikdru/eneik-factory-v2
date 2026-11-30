-- Manual rollback for V20261129231509618__create_weight_tier_and_entity_registry.sql.
-- Destructive: drops the canonical tier table and the entity registry.
-- Recovery procedure: re-run the forward migration to restore the empty schema;
-- entity rows must be re-ingested from docs/factory-2.0/ONTOLOGY_ENTITIES.json.

DROP INDEX IF EXISTS ix_entity_registry_tier_code;
DROP TABLE IF EXISTS entity_registry;
DROP TABLE IF EXISTS weight_tier;
