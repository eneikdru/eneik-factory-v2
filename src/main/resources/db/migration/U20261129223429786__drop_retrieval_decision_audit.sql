-- Manual rollback for V20261129223429786__create_retrieval_decision_audit.sql.
-- Destructive migration companion: documents the recovery procedure.
--
-- Procedure:
--   1. Export audit evidence before dropping (calibration history is not reproducible):
--        \copy (SELECT * FROM retrieval_run) TO 'retrieval_run_backup.csv' CSV HEADER
--        \copy (SELECT * FROM retrieval_selection) TO 'retrieval_selection_backup.csv' CSV HEADER
--   2. Drop the child table first so the FK never blocks the parent drop:
--        DROP TABLE IF EXISTS retrieval_selection;
--        DROP TABLE IF EXISTS retrieval_run;
--   3. Remove the Flyway history row for this version if a re-apply is intended.

DROP INDEX IF EXISTS ix_retrieval_selection_run_weight;
DROP INDEX IF EXISTS ix_retrieval_run_created_at;
DROP TABLE IF EXISTS retrieval_selection;
DROP TABLE IF EXISTS retrieval_run;
