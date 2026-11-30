# ADR-002: Runtime Contract

## Status

Accepted.

## Context

The runtime dispatches work to a multi-worker pool and runs Shadow A/B
comparisons between worker configurations. Scoring and weight calibration must
operate on recorded evidence, not on impressions, so the runtime contract
includes a persistence contract for dispatch telemetry and A/B outcomes.

## Decision

Evidence is persisted in four normalized tables, created by the single Flyway
migration `V20261129223435304__evidence_baseline_dispatch_and_ab_outcomes.sql`:

- `config_window` — one row per configuration version, with `opened_at` and a
  nullable `closed_at`. A window is *complete* only when `closed_at` is set;
  calibration queries must join through this table and filter
  `closed_at IS NOT NULL` so partial windows never enter a calibration cycle.
- `dispatch_attempt` — one row per dispatch attempt, storing `task_identity`,
  `attempt_no`, `worker_id`, `config_version`, `outcome`, `duration_ms`,
  `started_at`, `finished_at`. `UNIQUE (task_identity, attempt_no)` links every
  requeued attempt to one task identity; `config_version` is a foreign key to
  `config_window`, so no attempt can be recorded without the configuration in
  force.
- `ab_run` — one row per Shadow A/B run, keyed by `correlation_id`, carrying the
  single `task_input_ref` shared by both arms and the `config_version` in force.
- `ab_arm_outcome` — one row per arm (`control` / `treatment`) under a
  `correlation_id`, with `UNIQUE (correlation_id, arm)` guaranteeing exactly one
  outcome per arm per run.

Outcome values are constrained by CHECK constraints (`completed`, `failed`,
`requeued` for dispatch attempts; `completed`, `failed` for A/B arms), and
durations are constrained non-negative. Timestamps are stored with time zone.

## Consequences

- Calibration reads a single, complete-window-filtered evidence set.
- Requeue chains are reconstructible from `task_identity` alone.
- A/B comparisons are always paired: same correlation id, same task input
  reference, one outcome per arm.
- Schema changes remain versioned and transactional through Flyway; no
  out-of-band DDL is permitted.
