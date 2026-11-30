# Internal

## Measurement storage (slice 6c57f82d, BARCAN-TAG-08)

Evidence baseline for pool telemetry and Shadow A/B runs is persisted by the
Flyway migration `V20261129223435304__create_pool_measurement_evidence.sql`.

### Tables

- `configuration_window` — one row per configuration version; `closed_at` marks a
  complete window. Calibration queries only read closed windows.
- `task_identity` — stable identity shared by every attempt of the same task,
  including requeues after worker failure.
- `dispatch_attempt` — worker id, attempt ordinal, start/finish timestamps,
  duration, outcome and the configuration version in force. Terminal state is
  written with a guarded `UPDATE ... WHERE outcome IS NULL`.
- `ab_run` — Shadow A/B arms keyed by `(correlation_id, arm)`; both arms of a run
  share the same `correlation_id` and `task_input_ref`.

### Verification

`mvn -q -Dtest=MeasurementRepositoryTest test`
 Delivery Notes

This file holds internal delivery decisions produced by the Technical Product Manager role.
Each decision is a short, reviewable record. Implementation slices must conform to the
recorded semantics; any deviation must appear as an explicit diff against this file.

---

## DR-001 — Orchestration State Machine and Retry Policy

- **Status:** Accepted
- **Owner role (author):** BARCAN-TAG-09 (Technical Product Manager)
- **Next owner role:** BARCAN-TAG-02 (Backend Developer) — implement the state machine and retry policy exactly as recorded here in the orchestration service.
- **JTBD:** When implementing orchestration for this epic, the state model and retry policy are written down first, so implementation slices converge on one semantics instead of inventing parallel ones.
- **Scope of this record:** decision only. No code, schema, or configuration is changed by this record.

### 1. States

Every state is explicitly marked terminal (`T`) or non-terminal (`N`). A non-terminal
state must have at least one outgoing transition; a terminal state must have none.

| State | Terminal | Meaning |
|---|---|---|
| `PENDING` | N | Work item accepted, not yet claimed by a worker. |
| `CLAIMED` | N | A worker holds a lease on the item. |
| `RUNNING` | N | Worker is actively executing the stage. |
| `AWAITING_RETRY` | N | A failed attempt is recorded; the item waits for the next attempt. |
| `SUCCEEDED` | T | Stage completed and its result was durably committed. |
| `FAILED` | T | Retry budget exhausted or a non-retryable error occurred. |
| `CANCELLED` | T | Operator or upstream cancelled the item before completion. |

### 2. Transitions

Every transition has exactly one defined trigger. No transition is implicit.

| From | To | Trigger |
|---|---|---|
| `PENDING` | `CLAIMED` | A worker atomically claims the item (conditional update on `state = PENDING`). |
| `PENDING` | `CANCELLED` | Cancellation requested before any claim. |
| `CLAIMED` | `RUNNING` | Worker begins execution of the stage. |
| `CLAIMED` | `AWAITING_RETRY` | Lease expires without the worker starting (stale claim reclaimed). |
| `CLAIMED` | `CANCELLED` | Cancellation requested while claimed. |
| `RUNNING` | `SUCCEEDED` | Stage result durably committed. |
| `RUNNING` | `AWAITING_RETRY` | Attempt failed with a retryable error and attempts remain. |
| `RUNNING` | `FAILED` | Attempt failed with a non-retryable error, or attempts are exhausted. |
| `RUNNING` | `CANCELLED` | Cancellation observed at a stage checkpoint. |
| `AWAITING_RETRY` | `CLAIMED` | Back-off delay elapsed and a worker atomically claims the item. |
| `AWAITING_RETRY` | `FAILED` | Retry budget exhausted while waiting. |
| `AWAITING_RETRY` | `CANCELLED` | Cancellation requested while waiting. |

Terminal states (`SUCCEEDED`, `FAILED`, `CANCELLED`) have no outgoing transitions.

**Concurrency rule (mandatory):** every transition is applied as an atomically-guarded
update of the form `UPDATE ... WHERE id = ? AND state = <expected_from_state>`. A plain
read-then-save is forbidden: it leaves a window in which a concurrent request can move
the row and silently resurrect or duplicate finished work.

### 3. Retry policy (numeric)

- **Maximum attempts per stage:** `3` (attempt 1 is the initial run; attempts 2 and 3 are retries).
- **Back-off shape:** exponential with full jitter, base `2 s`, multiplier `2`.
  - Delay before attempt 2: `base * 2^0 = 2 s` (jittered uniformly in `[0, 2 s]`).
  - Delay before attempt 3: `base * 2^1 = 4 s` (jittered uniformly in `[0, 4 s]`).
  - Cap: `30 s` per delay.
- **Retryable errors:** transient I/O, timeout, lease loss, and any error explicitly classified retryable.
- **Non-retryable errors:** validation failures, contract violations, and authorization failures — these go straight to `FAILED` regardless of remaining attempts.
- **Exhaustion behaviour:** when the third attempt fails with a retryable error, the item
  transitions `RUNNING -> FAILED` (or `AWAITING_RETRY -> FAILED` if the budget is found
  exhausted while waiting). `FAILED` is terminal; no automatic re-entry. Recovery requires
  an explicit operator action that creates a new item, not a mutation of the terminal row.
- **Jitter source:** the random source used for jitter must be injectable/seedable so tests
  can fix a seed and reproduce the exact delay sequence.

### 4. Resume after restart — idempotency per stage

On restart, any item in `CLAIMED`, `RUNNING`, or `AWAITING_RETRY` is re-examined. Each
stage must be safe to re-execute. Idempotency requirements are named explicitly per stage:

| Stage | Idempotency requirement |
|---|---|
| `CLAIM` | Claim is a conditional update on `state = PENDING`; re-claiming an already-claimed item is a no-op that returns the current holder. |
| `EXECUTE` | The stage's side effect must be keyed by a stable idempotency key derived from `(item_id, stage, attempt-independent stage identity)`; re-execution with the same key must not duplicate the effect. |
| `COMMIT_RESULT` | Result persistence is an upsert keyed by `(item_id, stage)`; committing the same result twice leaves exactly one row with the same value. |
| `TRANSITION` | Every state write is the atomically-guarded conditional update from §2; replaying a transition whose `expected_from_state` no longer matches is a no-op, not an error. |
| `CANCEL` | Cancellation is idempotent: cancelling an already-terminal item is a no-op that reports the existing terminal state. |

A stage that cannot state its idempotency key is not ready to be implemented.

### 5. Drift control

A later implementation that contradicts this record must change this file in the same PR,
so the contradiction appears as a reviewable diff. Undocumented divergence from §1–§4 is a
defect, not an implementation choice.

### 6. Handoff

- **Next owner role:** BARCAN-TAG-02 (Backend Developer).
- **Next slice:** implement the states, transitions, retry policy, and per-stage idempotency
  keys above in the orchestration service, with focused tests covering: every transition's
  trigger, the numeric back-off sequence under a fixed seed, exhaustion to `FAILED`, and
  replay-safety of each stage after restart.
- **Out of scope for the next slice:** new features, schema changes beyond what the state
  machine strictly requires, and any change to the weighted-pattern or worker-pool logic.

### 7. Verification

This record is documentation only. Verification command and result:

```
git diff --stat -- docs/delivery/Internal.md
```

Result: the diff contains exactly one file, `docs/delivery/Internal.md`, with no source,
config, or test changes.
