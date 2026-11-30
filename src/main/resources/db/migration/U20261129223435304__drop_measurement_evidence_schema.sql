-- Manual rollback for V20261129223435304__create_measurement_evidence_schema.sql.
-- Destructive: drops the measurement evidence baseline tables and their indexes.
-- Run only after exporting pool_dispatch_attempt and ab_arm_outcome if the
-- evidence is still needed for calibration.

DROP INDEX IF EXISTS ab_arm_outcome_config_version_idx;
DROP INDEX IF EXISTS ab_arm_outcome_correlation_idx;
DROP TABLE IF EXISTS ab_arm_outcome;

DROP INDEX IF EXISTS pool_dispatch_attempt_correlation_idx;
DROP INDEX IF EXISTS pool_dispatch_attempt_config_version_idx;
DROP INDEX IF EXISTS pool_dispatch_attempt_task_identity_idx;
DROP TABLE IF EXISTS pool_dispatch_attempt;
