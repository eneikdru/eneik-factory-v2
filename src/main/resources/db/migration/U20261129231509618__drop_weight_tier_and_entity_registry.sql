-- Manual rollback for V20261129231509618__create_weight_tier_and_entity_registry.sql.
-- Destructive: drops the tiered weight metadata model and all registered entity weights.
-- Restore procedure: re-apply V20261129231509618 and re-ingest the entity registry from
-- docs/factory-2.0/ONTOLOGY_ENTITIES.json before dependent read models are queried again.

DROP INDEX IF EXISTS ix_weighted_entity_tier;
DROP TABLE IF EXISTS weighted_entity;
DROP TABLE IF EXISTS weight_tier;
