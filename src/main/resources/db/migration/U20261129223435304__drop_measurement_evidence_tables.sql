-- Manual rollback for V20261129223435304__create_measurement_evidence_tables.sql
-- Destructive migration companion: documents the recovery procedure.

DROP VIEW IF EXISTS calibration_evidence;
DROP TABLE IF EXISTS ab_arm_outcome;
DROP TABLE IF EXISTS dispatch_attempt;
