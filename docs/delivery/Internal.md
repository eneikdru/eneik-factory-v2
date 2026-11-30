# Internal Delivery Notes

This file holds delivery decisions produced by the Technical Product Manager role
(BARCAN-TAG-09). Each entry is a decision record: it fixes semantics that later
implementation slices must follow, so that parallel slices converge instead of
inventing their own variants. A later implementation that contradicts a record
here must show up as a reviewable diff against this file, not as undocumented
drift.

---

## DR-001 — Orchestration state machine and retry policy

- **Status:** Accepted
- **Owner role:** BARCAN-TAG-09 (Technical Product Manager)
- **Source wishlist item:** 1889fcb5-25d8-4eb0-b74f-82028edc9870
- **JTBD:** When implementing orchestration for this epic, I want the state model
  and retry policy written down as a decision record first, so that
  implementation slices converge on one semantics instead of inventing parallel
  ones.
- **Scope of this record:** semantics only. No code, no schema, no migration is
  introduced by this record.

### 1. States

Every unit of orchestrated work (one "run") is in exactly one state at a time.
`Terminal` means no further transition is possible without creating a new run.

| State | Terminal | Meaning |
|---|---|---|
| `PENDING` | no | Run is registered but no stage has started. |
| `RUNNING` | no | At least one stage is executing. |
| `RETRY_WAIT` | no | A stage failed with a retryable error; the run is waiting for its next attempt. |
| `BLOCKED` | no | A stage failed with a non-retryable error, or a human/operator decision is required. Requires an explicit external trigger to leave. |
| `SUCCEEDED` | yes | All stages completed and their postconditions were verified. |
| `FAILED` | yes | Retries were exhausted, or a non-retryable error was accepted as final. |
| `CANCELLED` | yes | An operator cancelled the run before it reached a terminal state. |

Invariant: a run in a terminal state is never written again. Any write that
changes state must be an atomically-guarded update conditioned on the currently
observed state (`UPDATE ... WHERE id = ? AND state = ?` or the ORM equivalent),
never a plain read-then-save. A losing concurrent writer must observe zero rows
affected and treat that as "someone else already advanced this run".

### 2. Transitions

Every transition below has exactly one trigger. No transition is implicit.

| From | To | Trigger |
|---|---|---|
| `PENDING` | `RUNNING` | Scheduler claims the run (atomic claim on `state = PENDING`). |
| `PENDING` | `CANCELLED` | Operator cancel request. |
| `RUNNING` | `SUCCEEDED` | Final stage postcondition verified. |
| `RUNNING` | `RETRY_WAIT` | Stage raised a retryable error and `attempt < max_attempts`. |
| `RUNNING` | `FAILED` | Stage raised a retryable error and `attempt == max_attempts`. |
| `RUNNING` | `BLOCKED` | Stage raised a non-retryable error, or a required external decision is missing. |
| `RUNNING` | `CANCELLED` | Operator cancel request observed at a stage boundary. |
| `RETRY_WAIT` | `RUNNING` | Back-off deadline reached and the run is re-claimed (atomic claim on `state = RETRY_WAIT`). |
| `RETRY_WAIT` | `CANCELLED` | Operator cancel request. |
| `BLOCKED` | `RUNNING` | Explicit operator/owner resume trigger. |
| `BLOCKED` | `CANCELLED` | Operator cancel request. |

No transition out of `SUCCEEDED`, `FAILED`, or `CANCELLED` exists. Re-running a
finished unit of work means creating a new run, never reviving a terminal one.

### 3. Retry policy (numeric)

- **Attempt counting:** `attempt` starts at `1` for the first execution of a
  stage. `max_attempts = 3` per stage (i.e. at most 2 retries after the first
  failure).
- **Back-off shape:** exponential with full jitter.
  - Base delay `b = 2 s`.
  - Nominal delay for attempt `n` (n = 1, 2): `d(n) = b * 2^(n-1)`, giving
    `2 s` then `4 s`.
  - Applied delay is drawn uniformly from `[0, d(n)]` (full jitter).
  - The jitter source must be injectable/seedable so tests can pin it.
- **Exhaustion behaviour:** when a retryable error occurs at
  `attempt == max_attempts`, the run transitions to `FAILED` (terminal). The
  last error is recorded on the run; no further automatic attempt is scheduled.
- **Non-retryable errors** skip `RETRY_WAIT` entirely and go straight to
  `BLOCKED`, regardless of remaining attempts.
- **Cancellation** is checked at every stage boundary and before every retry
  wake-up; a cancel wins over a pending retry.

### 4. Resume after restart — idempotency per stage

A process restart must be able to resume a run from its persisted state without
duplicating side effects. Each stage therefore declares its idempotency
requirement explicitly:

| Stage | Idempotency requirement |
|---|---|
| Claim / dispatch | Claiming a run is an atomic conditional update on the observed state; a duplicate claim attempt must affect zero rows and be a no-op. |
| External side-effect call | Must carry a stable idempotency key derived from `(run_id, stage, attempt-independent stage key)` so a replayed call is deduplicated by the callee or by a recorded result. |
| Persisted result write | Must be an upsert keyed by `(run_id, stage)`; writing the same result twice must leave the stored value unchanged. |
| State transition | Must be the atomically-guarded update from §1; a replay that finds the run already past the expected state is a no-op, not an error. |
| Retry scheduling | Scheduling the same `(run_id, stage, attempt)` twice must collapse to one pending wake-up. |

Rule: any stage that cannot state its idempotency requirement in the table
above is not ready to be implemented.

### 5. Handoff

- **Next owner role:** BARCAN-TAG-02 (Backend Developer) — implement the state
  machine and retry policy exactly as specified in §1–§4, with the atomic
  guarded-update rule from §1 as a hard requirement.
- **Follow-up (not this slice):** a QA slice (BARCAN-TAG-06) to cover the
  transition table and retry exhaustion numerically once the implementation
  exists.
- **Contradiction rule:** if implementation needs semantics that differ from
  this record, the change must be proposed as a diff to this file in the same
  PR, so the divergence is reviewable.
