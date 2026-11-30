# Measurement Evidence Data Model

Scope: storage for pool dispatch telemetry and Shadow A/B outcomes so that
scoring and calibration operate on recorded evidence rather than impressions.

## Tables

### `dispatch_attempt`
One row per dispatch attempt of a task on a worker.

| Column | Type | Meaning |
| --- | --- | --- |
| `id` | BIGSERIAL | Surrogate key. |
| `task_identity` | VARCHAR(128) | Stable identity of the logical task; shared by every attempt. |
| `correlation_id` | VARCHAR(128) | Groups attempts and A/B arms belonging to one dispatch. |
| `worker_id` | VARCHAR(128) | Worker that executed the attempt. |
| `configuration_version` | VARCHAR(64) | Configuration in force during the attempt. |
| `attempt_number` | INTEGER | 1-based ordinal within `task_identity`. |
| `outcome` | VARCHAR(16) | `COMPLETED`, `FAILED` or `REQUEUED`. |
| `duration_ms` | BIGINT | Wall-clock duration, non-negative. |
| `started_at` / `finished_at` | TIMESTAMPTZ | Attempt window; `finished_at >= started_at`. |

`UNIQUE (task_identity, attempt_number)` makes a requeue a new row under the
same task identity instead of an overwrite, so both attempts remain queryable.

### `ab_run`
One row per arm of a Shadow A/B run.

| Column | Type | Meaning |
| --- | --- | --- |
| `id` | BIGSERIAL | Surrogate key. |
| `correlation_id` | VARCHAR(128) | Shared by both arms of one run. |
| `task_identity` | VARCHAR(128) | Logical task under test. |
| `task_input_ref` | VARCHAR(256) | Reference to the identical task input used by both arms. |
| `arm` | VARCHAR(16) | `CONTROL` or `TREATMENT`. |
| `worker_id` | VARCHAR(128) | Worker that executed the arm. |
| `configuration_version` | VARCHAR(64) | Configuration in force during the arm. |
| `outcome` | VARCHAR(16) | `COMPLETED` or `FAILED`. |
| `duration_ms` | BIGINT | Wall-clock duration, non-negative. |
| `started_at` / `finished_at` | TIMESTAMPTZ | Arm window; `finished_at >= started_at`. |

`UNIQUE (correlation_id, arm)` guarantees exactly one row per arm per run, so a
retried write cannot silently duplicate an arm's evidence.

## Calibration windows

Both tables index `(configuration_version, finished_at)`. A calibration cycle
queries a single `configuration_version` over a half-open time window
(`finished_at >= start AND finished_at < end`), which excludes records produced
under a different configuration and therefore cannot mix incomplete windows.

## Migration

`src/main/resources/db/migration/V20261129223435304__measurement_evidence_schema.sql`

## Verification

Apply the migration, then run the statements in
`src/test/resources/db/measurement_evidence_schema_test.sql` against the same
database. All statements must succeed; the inserts exercise the dispatch,
requeue-linkage, A/B correlation and calibration-window acceptance criteria.
