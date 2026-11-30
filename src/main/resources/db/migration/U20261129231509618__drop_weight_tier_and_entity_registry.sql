-- Manual rollback for V20261129231509618__create_weight_tier_and_entity_registry.sql.
-- Destructive: drops the entity registry first (FK dependency), then the tier table.
-- Run only after exporting entity_weight_registry if its rows must be preserved.

DROP INDEX IF EXISTS ix_entity_weight_registry_tier;
DROP TABLE IF EXISTS entity_weight_registry;
DROP TABLE IF EXISTS weight_tier;
