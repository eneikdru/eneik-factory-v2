-- Manual rollback for V20261129231509618__create_weight_tier_and_entity_registry.sql
-- Destructive: drops the tier table and all per-entity weight metadata.
-- Restore procedure: re-apply the forward migration and reload entity_weight
-- from docs/factory-2.0/ONTOLOGY_ENTITIES.json via the registry loader.

DROP INDEX IF EXISTS ix_entity_weight_tier;
DROP TABLE IF EXISTS entity_weight;
DROP TABLE IF EXISTS weight_tier;
