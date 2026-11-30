-- Rollback for V20261129231506472__create_ontology_entity_registry.sql
-- Non-destructive to any other table: drops only the ontology registry objects
-- created by that migration.

DROP INDEX IF EXISTS ix_ontology_entity_slot_code;

DROP TABLE IF EXISTS ontology_entity;
