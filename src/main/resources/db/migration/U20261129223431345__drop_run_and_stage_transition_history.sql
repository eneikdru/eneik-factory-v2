-- Manual rollback for V20261129223431345__create_run_and_stage_transition_history.sql
-- Destructive: drops the run persistence tables and all recorded history.
-- Apply only after exporting run and run_stage_transition for diagnosis.

DROP INDEX IF EXISTS ix_run_stage_transition_run_recorded;
DROP TABLE IF EXISTS run_stage_transition;
DROP INDEX IF EXISTS ix_run_status_heartbeat;
DROP TABLE IF EXISTS run;
