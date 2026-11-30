# Data Model: Run and Stage-Transition History

This document defines the persistence model backing durable run execution:
resume after a crash, diagnosis of past runs, and stall detection all read
from the same authoritative history.

## Entities

### `run`

One row per workflow execution.

| Column | Type | Notes |
| --- | --- | --- |
| `id` | `UUID` | Primary key, assigned by the caller. |
| `workflow_key` | `VARCHAR(200)` | Logical workflow identity. |
| `status` | `VARCHAR(32)` | `PENDING`, `RUNNING`, `SUCCEEDED`, `FAILED`, `CANCELLED`. |
| `current_stage` | `VARCHAR(100)` | Stage currently executing, if any. |
| `last_successful_stage` | `VARCHAR(100)` | Resume point after a crash. |
| `version` | `BIGINT` | Optimistic-concurrency token for compare-and-swap. |
| `stall_timeout_seconds` | `INTEGER` | Per-run heartbeat budget. |
| `heartbeat_at` | `TIMESTAMPTZ` | Last observed liveness signal. |
| `failure_reason` | `VARCHAR(64)` | Required when `status = 'FAILED'`; e.g. `STALL`. |
| `started_at` / `updated_at` / `finished_at` | `TIMESTAMPTZ` | Lifecycle timestamps. |

Terminal statuses (`SUCCEEDED`, `FAILED`, `CANCELLED`) are absorbing: the
`ck_run_finished_at` constraint forces `finished_at` to be set exactly when the
run is terminal, and the application must transition with a guarded update
(`UPDATE run SET ... WHERE id = ? AND status = ? AND version = ?`).

### `run_stage_transition`

Append-only history. One row per stage event, written in a single atomic
`INSERT` together with the corresponding `run` update in the same transaction.

| Column | Type | Notes |
| --- | --- | --- |
| `id` | `BIGINT` identity | Primary key. |
| `run_id` | `UUID` | FK to `run`, `ON DELETE CASCADE`. |
| `stage` | `VARCHAR(100)` | Stage name. |
| `outcome` | `VARCHAR(32)` | `STARTED`, `SUCCEEDED`, `FAILED`, `SKIPPED`. |
| `duration_millis` | `BIGINT` | Non-negative; `0` for `STARTED`. |
| `attempt` | `INTEGER` | 1-based attempt counter for the stage. |
| `detail` | `VARCHAR(2000)` | Optional diagnostic text. |
| `occurred_at` | `TIMESTAMPTZ` | Event time. |

## Invariants

1. **Atomic transition write.** A stage completion is persisted as one
   transaction: `INSERT` into `run_stage_transition` plus a guarded `UPDATE` of
   `run` (`last_successful_stage`, `current_stage`, `version`, `updated_at`).
2. **No repeated completed stage.** `ux_run_stage_transition_succeeded` is a
   partial unique index on `(run_id, stage)` where `outcome = 'SUCCEEDED'`; a
   resumed run cannot record the same stage as successful twice.
3. **Compare-and-swap.** Concurrent writers for the same run must include
   `AND version = :expectedVersion` in their `UPDATE`; a zero-row result means a
   lost-update was prevented and the caller must reload and retry.
4. **Stall detection.** A run is stalled when `status = 'RUNNING'` and
   `heartbeat_at < now() - stall_timeout_seconds`. The detector marks it
   `FAILED` with `failure_reason = 'STALL'` using the same guarded update.
5. **Resume.** On reload, the executor resumes from `last_successful_stage` and
   skips any stage already present with `outcome = 'SUCCEEDED'`.

## Migration

`src/main/resources/db/migration/V20261129223431345__create_run_and_stage_transition.sql`

## Verification

```
mvn -q -DskipTests=false test
```

Schema is exercised by the persistence tests added alongside the repository
layer; the migration is applied by Flyway on application startup.
