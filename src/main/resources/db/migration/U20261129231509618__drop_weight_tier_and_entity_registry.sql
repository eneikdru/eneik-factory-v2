-- Rollback for V20261129231509618__create_weight_tier_and_entity_registry.sql
-- Manual recovery: re-apply the forward migration to restore the tier table
-- and the seeded T1/T2/T3 rows. Entity rows are not recoverable from this
-- script; restore them from the ontology catalogue (docs/factory-2.0/ONTOLOGY_ENTITIES.json).

DROP INDEX IF EXISTS idx_entity_registry_tier;
DROP TABLE IF EXISTS entity_registry;
DROP TABLE IF EXISTS weight_tier;
