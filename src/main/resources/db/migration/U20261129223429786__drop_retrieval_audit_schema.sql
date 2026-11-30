-- Manual recovery procedure for V20261129223429786__create_retrieval_audit_schema.sql
-- Destructive: dropping these tables discards all stored retrieval decisions.
-- Before running, export the audit trail:
--   COPY retrieval_run TO '/backup/retrieval_run.csv' WITH (FORMAT csv, HEADER true);
--   COPY retrieval_selection TO '/backup/retrieval_selection.csv' WITH (FORMAT csv, HEADER true);
-- Restore by re-running the forward migration and re-importing the CSVs in
-- retrieval_run -> retrieval_selection order (FK dependency).

DROP TABLE IF EXISTS retrieval_selection;
DROP TABLE IF EXISTS retrieval_run;
