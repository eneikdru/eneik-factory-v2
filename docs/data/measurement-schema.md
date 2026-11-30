# Measurement Storage Schema (logical contract)

Status: logical contract only. No physical migration is introduced by this slice because the
application currently declares no datasource, no JDBC/JPA dependency and no `db/migration`
directory. The physical Flyway migration that realises this contract is a follow-up slice and
must reuse the reserved version `V20261129223435304`.

## Purpose

Store every pool dispatch and every Shadow A/B outcome together with the configuration that was
in force at the moment of the dispatch, so that scoring and weight calibration operate on
recorded evidence rather than on impressions.

## Entities

### `task_identity`

One row per logical unit of work, stable across worker failures and requeues.

| Column | Type | Constraints |
| --- | --- | --- |
| `task_id` | `UUID` | primary key |
| `input_ref` | `TEXT` | not null; content-addressed reference to the task input, never the payload itself |
| `created_at` | `TIMESTAMPTZ` | not null |

### `config_window`

One row per interval during which a single configuration version was in force. Calibration may
only read attempts whose entire lifetime falls inside one complete window.

| Column | Type | Constraints |
| --- | --- | --- |
| `config_version` | `TEXT` | primary key |
| `opened_at` | `TIMESTAMPTZ` | not null |
| `closed_at` | `TIMESTAMPTZ` | null while the window is still open |
| `is_complete` | `BOOLEAN` | not null, default `false`; set to `true` exactly when `closed_at` is written |

Invariant: `is_complete = true` if and only if `closed_at IS NOT NULL`.

### `dispatch_attempt`

One row per worker attempt. A requeued task produces a second row with the same `task_id` and a
higher `attempt_no`, so both attempts are linked to one task identity.

| Column | Type | Constraints |
| --- | --- | --- |
| `attempt_id` | `UUID` | primary key |
| `task_id` | `UUID` | not null, references `task_identity(task_id)` |
| `attempt_no` | `INTEGER` | not null, `>= 1` |
| `worker_id` | `TEXT` | not null |
| `config_version` | `TEXT` | not null, references `config_window(config_version)` |
| `started_at` | `TIMESTAMPTZ` | not null |
| `finished_at` | `TIMESTAMPTZ` | null while running |
| `duration_ms` | `BIGINT` | null while running; `>= 0` when present |
| `outcome` | `TEXT` | null while running; one of `completed`, `failed`, `abandoned` |
| `correlation_id` | `UUID` | not null; shared by both arms of one Shadow A/B run |
| `arm` | `TEXT` | null for ordinary dispatches; `control` or `treatment` inside an A/B run |

Constraints:

- `UNIQUE (task_id, attempt_no)` — attempt numbering is dense and collision-free per task.
- `CHECK (finished_at IS NULL OR finished_at >= started_at)`.
- `CHECK (outcome IS NULL OR outcome IN ('completed', 'failed', 'abandoned'))`.
- `CHECK (arm IS NULL OR arm IN ('control', 'treatment'))`.
- Terminal fields are written together: a row is either fully running (`finished_at`, `duration_ms`,
  `outcome` all null) or fully terminal (all three non-null).

## Acceptance-criteria mapping

1. *Dispatch record stores worker id, duration, outcome and configuration version* —
   `dispatch_attempt(worker_id, duration_ms, outcome, config_version)`.
2. *Shadow A/B arms share a correlation id and an identical task input reference* — both arms
   carry the same `correlation_id` and the same `task_id`, and `task_identity.input_ref` is
   immutable, so the input reference is identical by construction.
3. *Requeued task links both attempts to one task identity* — `dispatch_attempt.task_id` plus
   `UNIQUE (task_id, attempt_no)`.
4. *Calibration reads only complete configuration windows* — a calibration query joins
   `dispatch_attempt` to `config_window` and filters on `is_complete = true` together with
   `started_at >= opened_at AND finished_at <= closed_at`.

## Retention

Attempt rows are retained for the lifetime of their `config_window` plus one full calibration
cycle. Deleting a `config_window` row is prohibited while any `dispatch_attempt` references it
(`ON DELETE RESTRICT`), so evidence can never be orphaned from the configuration that produced it.

## Follow-up

The physical migration (`V20261129223435304`) must be authored by the slice that introduces the
datasource, and must be accompanied by a rollback note if any statement is destructive.
