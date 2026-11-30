# Internal Delivery Notes

This file holds delivery decisions produced by the Technical Product Manager role
(BARCAN-TAG-09). Each entry is a decision record: it fixes semantics that later
implementation slices must converge on, so that divergence shows up as a reviewable
diff instead of undocumented drift.

---

## DR-001 — Orchestration state machine and retry policy

- **Status:** Accepted
- **Owner of this record:** BARCAN-TAG-09 (Technical Product Manager)
- **Next owner role:** BARCAN-TAG-02 (Backend Dev) — implement the state machine exactly as specified here
- **JTBD served:** When implementing orchestration for this epic, the state model and
  retry policy are written down first, so implementation slices converge on one
  semantics instead of inventing parallel ones.
- **Scope of this record:** semantics only. No code, no schema, no API shape is
  decided here beyond what is needed to make the semantics unambiguous.

### 1. States

Every state is marked **terminal** or **non-terminal**. A terminal state admits no
outgoing transition; a non-terminal state must have at least one outgoing transition.

| State | Terminal? | Meaning |
|---|---|---|
| `PENDING` | non-terminal | Work item accepted, not yet claimed by a worker. |
| `CLAIMED` | non-terminal | A worker holds the item; no side effects have been committed yet. |
| `RUNNING` | non-terminal | The worker is executing the stage; side effects may be partially applied. |
| `SUCCEEDED` | **terminal** | The stage completed and its result was committed. |
| `FAILED` | **terminal** | Retries are exhausted or the failure is non-retryable. |
| `CANCELLED` | **terminal** | An operator or upstream decision stopped the item. |

`SUCCEEDED`, `FAILED` and `CANCELLED` are the only terminal states. There is no
implicit "done" state and no state that is terminal for some inputs and not others.

### 2. Transitions

Every transition below has exactly one defined trigger. Any transition not listed
here is forbidden and must be rejected, not silently ignored.

| From | To | Trigger |
|---|---|---|
| `PENDING` | `CLAIMED` | A worker atomically claims the item (conditional update on `PENDING`). |
| `PENDING` | `CANCELLED` | Operator or upstream cancellation arrives before any claim. |
| `CLAIMED` | `RUNNING` | The worker begins executing the stage. |
| `CLAIMED` | `PENDING` | The claim lease expires without the worker starting (worker died). |
| `CLAIMED` | `CANCELLED` | Cancellation arrives while claimed but not yet running. |
| `RUNNING` | `SUCCEEDED` | The stage reports success and its result is committed. |
| `RUNNING` | `PENDING` | The attempt failed and the retry budget is **not** exhausted. |
| `RUNNING` | `FAILED` | The attempt failed and the retry budget **is** exhausted, or the failure is classified non-retryable. |
| `RUNNING` | `CANCELLED` | Cancellation is observed at a stage checkpoint. |

Notes that make the table unambiguous:

- `RUNNING -> PENDING` is the only retry edge. Retries re-enter the same state
  machine from the top; they do not get a separate `RETRYING` state.
- `RUNNING -> SUCCEEDED` and `RUNNING -> FAILED` are mutually exclusive and are
  decided by the retry policy in section 3, not by the worker's own opinion.
- Cancellation is only honoured at `PENDING`, `CLAIMED` and at a `RUNNING`
  checkpoint. It is never honoured between a success report and its commit.

### 3. Retry policy (numeric)

- **Maximum attempts per stage:** `3` (the first attempt plus `2` retries).
- **Back-off shape:** exponential, base `2`, with full jitter.
  - Delay before retry `n` (where `n = 1` is the first retry):
    `delay_n = random_uniform(0, base_delay_ms * 2^(n-1))`.
  - `base_delay_ms = 500`. So the delay ceilings are `500 ms` (retry 1) and
    `1000 ms` (retry 2); the actual delay is drawn uniformly in `[0, ceiling]`.
  - The jitter source must be injectable/seedable so tests can fix it.
- **Exhaustion behaviour:** after the 3rd attempt fails, the item transitions
  `RUNNING -> FAILED` and **no further attempts are scheduled**. `FAILED` is
  terminal; re-running the item requires a new work item, not a state edit.
- **Non-retryable failures:** a failure classified as non-retryable transitions
  `RUNNING -> FAILED` immediately, regardless of remaining attempts.
- **Attempt counter:** incremented on entering `RUNNING`, persisted with the state
  change, and never reset by a resume (see section 4).

### 4. Resume after restart — idempotency per stage

A restart may interrupt the process at any point. On resume, the item is re-read
from storage and continues from its persisted state. Each stage must therefore be
idempotent under replay:

| Stage | Idempotency requirement |
|---|---|
| Claim (`PENDING -> CLAIMED`) | The claim is a single conditional update guarded on `state = PENDING`. A second concurrent claim must affect `0` rows and be treated as "already claimed", never as a new claim. |
| Start (`CLAIMED -> RUNNING`) | Re-entering `RUNNING` for an item already in `RUNNING` is a no-op; the attempt counter is not incremented twice for the same attempt. |
| Execute (side effects) | Every externally visible side effect must be keyed by a deterministic idempotency key derived from `(work_item_id, stage, attempt)`. Replaying the same attempt must not duplicate the effect. |
| Commit (`RUNNING -> SUCCEEDED`) | The success write is a conditional update guarded on `state = RUNNING`. If the row is already `SUCCEEDED`, the write affects `0` rows and is treated as success, not as an error. |
| Retry (`RUNNING -> PENDING`) | The retry write is a conditional update guarded on `state = RUNNING` **and** the persisted attempt counter. A stale writer must not resurrect an item that has already moved on. |
| Fail (`RUNNING -> FAILED`) | Same guard as retry: conditional on `state = RUNNING`. A late failure report for an already-terminal item is discarded, not applied. |
| Cancel (any -> `CANCELLED`) | Conditional on the current state being one of the states from which cancellation is allowed. Cancelling an already-terminal item is a no-op. |

**Hard rule (atomic guarded writes):** every state write is a conditional update of
the form `UPDATE ... WHERE id = ? AND state = ?` (or the ORM equivalent). A plain
read-then-save is forbidden for any state transition, because it leaves a window in
which a concurrent request can change the row and silently resurrect or duplicate
finished work.

### 5. How a contradiction becomes visible

If a later implementation slice needs a state, transition, retry number or
idempotency rule that differs from this record, the slice must edit this record in
the same PR. The diff on this file is then the reviewable evidence of the change;
an implementation that diverges without touching this file is a defect.

### 6. Explicitly out of scope for this record

- Storage schema, table names and migration files.
- API endpoints, request/response shapes and DTOs.
- Worker pool sizing, scheduling and weighted-pattern ranking.
- Observability, metrics and alerting.

These are follow-up slices and must not be pulled into the implementation of DR-001.

### 7. Handoff

**Next owner role:** BARCAN-TAG-02 (Backend Dev).
**Next slice:** implement the state machine, retry policy and guarded writes exactly
as specified in sections 1–4, with unit tests covering every transition in the table
and every idempotency row in section 4.
**Verification for this record:** `git diff --stat -- docs/delivery/Internal.md`
shows only this file changed; the record contains no code and no schema.
