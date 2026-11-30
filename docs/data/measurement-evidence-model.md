# Measurement Evidence Model

This document describes the storage model that backs the epic's evidence baseline:
pool telemetry and Shadow A/B runs must be persisted so that scoring and
calibration operate on recorded evidence rather than impressions.

## Purpose

Every pool dispatch and every Shadow A/B arm outcome is stored together with the
configuration version that was in force when it ran. Calibration queries can then
restrict themselves to a complete configuration window and compare like with
like.

## Tables

### `pool_dispatch_attempt`

One row per dispatch attempt of a task to a worker.

| Column | Type | Notes |
|---|---|---|
| `id` | `BIGSERIAL` | Surrogate primary key. |
| `task_identity` | `VARCHAR(128)` | Stable identity of the logical task. Requeues of the same task share this value, which is how both attempts are linked to one task identity. |
| `attempt_number` | `INTEGER` | 1-based ordinal of the attempt for this `task_identity`. |
| `worker_id` | `VARCHAR(128)` | Identifier of the worker that executed the attempt. |
| `duration_millis` | `BIGINT` | Wall-clock duration of the attempt in milliseconds. |
| `outcome` | `VARCHAR(32)` | Terminal outcome (`COMPLETED`, `FAILED`, `REQUEUED`, ...). |
| `configuration_version` | `VARCHAR(64)` | Opaque reference to the configuration in force. Never parsed by storage. |
| `task_input_reference` | `VARCHAR(256)` | Reference to the immutable task input used by the attempt. |
| `correlation_id` | `VARCHAR(128)` | Groups attempts that belong to the same logical run (including both A/B arms). |
| `recorded_at` | `TIMESTAMPTZ` | When the attempt was recorded. |

Constraints:

- `UNIQUE (task_identity, attempt_number)` — an attempt ordinal is unique per task.
- `UNIQUE (correlation_id, worker_id, attempt_number)` — prevents duplicate
  recording of the same attempt under the same correlation.
- Index on `(configuration_version, recorded_at)` for calibration window queries.
- Index on `(task_identity)` for requeue linkage queries.

### `ab_arm_outcome`

One row per arm of a Shadow A/B run.

| Column | Type | Notes |
|---|---|---|
| `id` | `BIGSERIAL` | Surrogate primary key. |
| `correlation_id` | `VARCHAR(128)` | Shared by both arms of the same run. |
| `arm` | `VARCHAR(16)` | `A` or `B`. |
| `task_identity` | `VARCHAR(128)` | Logical task identity, same value as the dispatch attempt. |
| `task_input_reference` | `VARCHAR(256)` | Must be identical across both arms of one correlation. |
| `worker_id` | `VARCHAR(128)` | Worker that executed the arm. |
| `duration_millis` | `BIGINT` | Wall-clock duration of the arm. |
| `outcome` | `VARCHAR(32)` | Terminal outcome of the arm. |
| `configuration_version` | `VARCHAR(64)` | Opaque configuration reference in force for the arm. |
| `recorded_at` | `TIMESTAMPTZ` | When the arm outcome was recorded. |

Constraints:

- `UNIQUE (correlation_id, arm)` — one row per arm per correlation.
- `CHECK (arm IN ('A', 'B'))`.
- Index on `(correlation_id)` for pairing both arms.
- Index on `(configuration_version, recorded_at)` for calibration window queries.

## Invariants

1. **Lineage.** Every row carries `configuration_version` and
   `task_input_reference`. A row without lineage is not evidence.
2. **Coherence.** Both A/B arms of one run share `correlation_id` and the same
   `task_input_reference`; a mismatch is a data error, not a calibration input.
3. **Task identity.** Requeued attempts of the same logical task share
   `task_identity`; `attempt_number` distinguishes them.
4. **Configuration window.** Calibration queries filter on
   `configuration_version` and a bounded `recorded_at` range, so only records
   from a complete configuration window are returned.

## Migration

The schema is created by the Flyway migration
`V20261129223435304__create_measurement_evidence_schema.sql`.
