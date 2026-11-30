-- Manual rollback for V20261129231509618__create_weight_tier_and_entity_registry.sql.
-- Destructive: drops the entity registry first (FK dependent), then the tier table.

DROP INDEX IF EXISTS ix_entity_weight_registry_tier;
DROP TABLE IF EXISTS entity_weight_registry;
DROP TABLE IF EXISTS weight_tier;
