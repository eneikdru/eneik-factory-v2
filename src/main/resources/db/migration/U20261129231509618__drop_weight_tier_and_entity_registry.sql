-- Rollback for V20261129231509618. Destructive migration requires a documented undo.
-- Manual procedure: drop dependent table first, then the tier table.

DROP INDEX IF EXISTS ix_entity_registry_tier;
DROP TABLE IF EXISTS entity_registry;
DROP TABLE IF EXISTS weight_tier;
