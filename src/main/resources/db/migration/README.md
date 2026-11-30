# Database migrations

Flyway migrations for the run persistence slice.

## Verification

Apply against a throwaway PostgreSQL instance and confirm the schema is created:

```
psql "$DATABASE_URL" -v ON_ERROR_STOP=1 -f V20261129223431345__create_run_and_stage_transition_history.sql
psql "$DATABASE_URL" -c "\d run" -c "\d run_stage_transition"
```

Expected: both tables exist, `run.version` is `bigint NOT NULL DEFAULT 0`, and
`run_stage_transition` carries `uq_run_stage_transition_attempt`.

## Concurrency contract

State changes on `run` must be compare-and-swap updates:

```sql
UPDATE run
   SET status = ?, current_stage = ?, version = version + 1, updated_at = CURRENT_TIMESTAMP
 WHERE id = ? AND version = ?;
```

A zero-row result means another writer won the race; the caller must reload and
re-evaluate rather than retry blindly.
