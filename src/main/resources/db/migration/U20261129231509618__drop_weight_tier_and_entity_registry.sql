-- Rollback for V20261129231509618__create_weight_tier_and_entity_registry.sql
-- Drops the entity registry first (FK dependency), then the tier table.

DROP INDEX IF EXISTS ix_weighted_entity_tier;
DROP TABLE IF EXISTS weighted_entity;
DROP TABLE IF EXISTS weight_tier;
