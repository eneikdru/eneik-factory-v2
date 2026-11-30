# Measurement Evidence Schema

Data-layer slice for the evidence baseline: pool telemetry and Shadow A/B runs.
The goal is that scoring and calibration operate on stored evidence, not on
impressions. This document anchors the schema delivered in
`src/main/resources/db/migration/V20261129223435304__measurement_evidence_schema.sql`.

## Tables

### `config_window`
The unit of calibration admissibility. A window is identified by its
`config_version` and is *complete* only once `closed_at` is set. Calibration
queries must join through this table and filter `closed_at IS NOT NULL`, so
records produced while the configuration was still changing are never mixed
into a calibration cycle.

### `task_identity`
One logical unit of work, keyed by a stable `task_identity` string, carrying the
`task_input_ref` that identifies the exact input the work was dispatched with.
Requeues do not create a new identity.

### `ab_run`
One Shadow A/B comparison, keyed by `correlation_id`. Both arms of the run are
recorded against this row, so they necessarily share the same `task_identity`,
the same `task_input_ref` and the same `config_version`.

### `dispatch_attempt`
One dispatch of one task to one worker. Columns:

| Column | Meaning |
| --- | --- |
| `task_identity` | links every attempt (including requeues) to one task |
| `attempt_no` | 1-based ordering of attempts for that task |
| `worker_id` | the worker that executed the attempt |
| `duration_ms` | wall-clock duration, non-negative |
| `outcome` | `SUCCESS`, `FAILURE`, `TIMEOUT` or `CANCELLED` |
| `config_version` | the configuration in force at dispatch time |
| `correlation_id`, `arm` | set only for Shadow A/B attempts |

## Invariants enforced by the schema

1. **Dispatch evidence is complete.** `worker_id`, `duration_ms`, `outcome` and
   `config_version` are `NOT NULL`; a dispatch cannot be recorded without the
   configuration version that was in force.
2. **A/B arms are paired.** `uq_dispatch_attempt_run_arm` allows at most one row
   per `(correlation_id, arm)`, and `ab_run` fixes the shared `task_input_ref`,
   so both arms of a run are stored under one correlation id with an identical
   task input reference.
3. **Requeues stay linked.** `uq_dispatch_attempt_task_attempt` on
   `(task_identity, attempt_no)` means a task completed on a second worker keeps
   both attempts under one task identity, with distinct attempt numbers.
4. **Calibration sees only complete windows.** `dispatch_attempt.config_version`
   is a foreign key into `config_window`; filtering on `closed_at IS NOT NULL`
   restricts a calibration cycle to a complete configuration window.
5. **Arm and run are consistent.** `ck_dispatch_attempt_arm_requires_run`
   forbids an `arm` without a `correlation_id` and vice versa.

## Verification

The migration is additive and idempotent by construction (it creates new
objects only). Apply it against a scratch database and confirm the constraints:

```
psql "$DATABASE_URL" -v ON_ERROR_STOP=1 \
  -f src/main/resources/db/migration/V20261129223435304__measurement_evidence_schema.sql
```

Expected: the script completes without error and `\d dispatch_attempt` lists
the five constraints and the partial unique index above.

## Follow-ups (not in this slice)

- Java entity/repository layer and focused tests, once the application source
  tree exists.
- Retention policy for `dispatch_attempt` rows outside closed windows.
