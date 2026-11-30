-- Manual rollback for V20261129231509618__create_weight_tier_and_entity_registry.sql
--
-- This migration is destructive (it drops the tiered weight model). Flyway does
-- not run undo migrations automatically; this file documents the manual
-- procedure an operator must follow to restore the pre-migration state.
--
-- Procedure:
--   1. Take a logical backup of both tables before dropping anything:
--        pg_dump --table=entity_weight_registry --table=weight_tier <db> > weight_model_backup.sql
--   2. Verify the backup restores into a scratch database.
--   3. Run the statements below inside a single transaction.
--   4. Re-run the forward migration V20261129231509618 to recreate the schema
--      if the rollback was a mistake; the seed rows are re-inserted by it.

BEGIN;

DROP INDEX IF EXISTS ix_entity_weight_registry_tier;
DROP TABLE IF EXISTS entity_weight_registry;
DROP TABLE IF EXISTS weight_tier;

COMMIT;
