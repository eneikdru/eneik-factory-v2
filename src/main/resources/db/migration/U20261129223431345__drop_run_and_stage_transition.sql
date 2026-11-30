-- Manual rollback for V20261129223431345__create_run_and_stage_transition.sql
-- Destructive: drops the durable run history. Take a backup of `run` and
-- `stage_transition` before executing; completed stage history cannot be
-- reconstructed after this script runs.

DROP INDEX IF EXISTS ix_stage_transition_run_recorded;
DROP TABLE IF EXISTS stage_transition;

DROP INDEX IF EXISTS ix_run_status_heartbeat;
DROP TABLE IF EXISTS run;
