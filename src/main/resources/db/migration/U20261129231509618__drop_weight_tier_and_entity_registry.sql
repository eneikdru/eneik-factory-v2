-- Manual rollback for V20261129231509618__create_weight_tier_and_entity_registry.sql.
-- Destructive: drops the entity registry and its tier weight source of truth.
-- Restore procedure: re-apply the forward migration and reload entity rows from
-- docs/factory-2.0/ONTOLOGY_ENTITIES.json via the registry ingestion path.

DROP INDEX IF EXISTS ix_entity_registry_tier;
DROP TABLE IF EXISTS entity_registry;
DROP TABLE IF EXISTS weight_tier;
