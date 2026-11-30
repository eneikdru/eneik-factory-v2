# Measurement Evidence Schema

Data model backing the evidence baseline: pool dispatch telemetry, Shadow A/B
runs, and calibration windows. Implemented by the single Flyway migration
`V20261129223435304__measurement_evidence_baseline.sql`.

## Tables

### `measurement_config_version`
Registry of configuration versions. Every measurement row references the
configuration version that was in force when it was produced, so calibration
never mixes evidence from different configurations.

### `dispatch_attempt`
One row per dispatch attempt of a task to a worker.

| Column | Meaning |
| --- | --- |
| `task_identity` | Stable identity of the task across requeues |
| `attempt_no` | 1-based attempt counter, unique per `task_identity` |
| `correlation_id` | Groups attempts and A/B arms of one logical run |
| `worker_id` | Worker that executed the attempt |
| `config_version` | Configuration version in force at dispatch |
| `task_input_ref` | Reference to the immutable task input |
| `outcome` | `SUCCEEDED`, `FAILED` or `CANCELLED` |
| `duration_millis` | Non-negative execution duration |
| `started_at` / `finished_at` | Attempt bounds, `finished_at >= started_at` |

A requeued task that completes on another worker keeps the same
`task_identity` and gets the next `attempt_no`, so both attempts are linked to
one task identity.

### `shadow_ab_run`
One row per arm of a Shadow A/B run. `(correlation_id, arm)` is unique, so a
run has at most one `CONTROL` and one `TREATMENT` row; both arms of a run share
the same `correlation_id` and the same `task_input_ref`.

### `calibration_window`
A configuration window with `window_start < window_end` and an `is_complete`
flag. Calibration queries join `dispatch_attempt` to `calibration_window` on
`config_version` and restrict to `is_complete = TRUE` and
`finished_at BETWEEN window_start AND window_end`, so only records from a
complete configuration window are returned.

## Integrity rules

- Foreign keys tie every measurement row to a registered configuration version.
- Check constraints reject unknown outcomes, negative durations, inverted time
  ranges and non-positive attempt numbers.
- Uniqueness constraints make attempt numbering and A/B arm assignment
  idempotent at the storage layer.
