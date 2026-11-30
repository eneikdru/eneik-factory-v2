# ADR-003: Run and Stage-Transition Persistence

## Status

Accepted.

## Context

Resume, diagnosis and stall detection must all read from one authoritative history. A run that
keeps its progress only in memory cannot be resumed after a crash, cannot be diagnosed after the
fact, and cannot be checked for stalls without guessing.

## Decision

### Identity

- A run is identified by an opaque `run.id` (VARCHAR(64)).
- A stage transition is identified by a surrogate `stage_transition.id` and is additionally ordered
  within its run by `sequence_no`, unique per run. The pair `(run_id, sequence_no)` is the durable
  ordering key; `recorded_at` is informational and never used for ordering.

### Lifecycle

`run.status` is one of `RUNNING`, `COMPLETED`, `FAILED`, `STALLED`. Only `RUNNING` runs accept
heartbeats and transitions. `STALLED` is terminal for resume purposes: a stalled run is reported as
failed with a stall reason and is never silently resumed.

### Atomicity and concurrency

- Recording a transition inserts the history row and advances the run pointer in a single
transaction.
- The run pointer advance is an atomically-guarded update:
  `UPDATE run SET ... WHERE id = ? AND version = ? AND status = 'RUNNING'`. A stale version loses
  the compare-and-swap and raises `ConcurrentTransitionException`; the caller re-reads and decides.
  A plain read-then-save is forbidden here because it leaves a window in which a concurrent writer
  can silently resurrect or duplicate a finished stage.
- Stall marking is likewise guarded: `UPDATE ... WHERE id = ? AND status = 'RUNNING' AND
  heartbeat_at < ?`, so a run that heartbeats between the candidate scan and the update is not
  wrongly stalled.

### Stall semantics

A run is stalled when its `heartbeat_at` is older than the configured timeout at the moment the
stall detector runs. The detector records a human-readable `stall_reason` and moves the run to
`STALLED`.

### Types

`duration_ms` is a `BIGINT` of milliseconds, never a formatted string: the sense of the value
(duration) is preserved independently of any presentation format. `duration_ms >= 0` is enforced by
a check constraint.

## Consequences

- Resume reads `last_success_stage` (or the last `SUCCEEDED` transition) and continues from there;
  completed stages are never repeated.
- Diagnosis reads the full ordered history of a run.
- Stall detection is a single guarded statement per candidate run.
- The schema is normalized to 3NF: transitions reference their run by foreign key and carry no
  duplicated run attributes.
