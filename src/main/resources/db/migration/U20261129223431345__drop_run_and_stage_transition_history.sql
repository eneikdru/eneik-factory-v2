-- Rollback for V20261129223431345__create_run_and_stage_transition_history.sql
-- Role: BARCAN-TAG-08 (Data Engineer / DBA)
--
-- This migration is additive (new tables only) and therefore reversible without
-- manual data recovery. Dropping stage_transition first releases the foreign
-- key before run_history is dropped.

DROP INDEX IF EXISTS ix_stage_transition_run_occurred;
DROP INDEX IF EXISTS ix_stage_transition_run_outcome_occurred;
DROP TABLE IF EXISTS stage_transition;

DROP INDEX IF EXISTS ix_run_history_status_heartbeat;
DROP TABLE IF EXISTS run_history;
