-- Rollback for V20261129231509618__create_weight_tier_and_entity_registry.sql
-- Destructive: drops the tiered weight metadata tables. Manual recovery required
-- if weighted_entity rows were populated from a live registry snapshot.

DROP INDEX IF EXISTS ix_weighted_entity_tier;
DROP TABLE IF EXISTS weighted_entity;
DROP TABLE IF EXISTS weight_tier;
