-- Manual rollback for V20261129223431345__create_run_and_stage_transition_history.sql
-- Destructive: drops the run and stage-transition history. Take a backup of
-- orchestration_run and stage_transition before running this file.

DROP INDEX IF EXISTS uq_stage_transition_succeeded_stage;
DROP INDEX IF EXISTS ix_stage_transition_run_recorded;
DROP TABLE IF EXISTS stage_transition;

DROP INDEX IF EXISTS ix_orchestration_run_heartbeat_active;
DROP INDEX IF EXISTS ix_orchestration_run_status;
DROP TABLE IF EXISTS orchestration_run;
