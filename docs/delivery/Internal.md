# Internal Delivery Notes

This file holds delivery decisions produced by the Technical Product Manager role.
Each decision record is a handoff artifact: it fixes semantics so that later
implementation slices converge instead of inventing parallel ones. A later
implementation that contradicts a record must show up as a reviewable diff
against this file, not as undocumented drift.

---

## DR-001 — Orchestration state machine and retry policy

- **Status:** Accepted (decision record, no implementation in this slice)
- **Owner of this record:** BARCAN-TAG-09 (Technical Product Manager)
- **Next owner role:** BARCAN-TAG-02 (Backend Developer) — implement the state
  machine and retry policy exactly as specified below, with focused tests.
- **JTBD served:** When implementing orchestration for this epic, the state model
  and retry policy are written down first, so implementation slices converge on
  one semantics instead of inventing parallel ones.
- **Scope of this record:** semantics only. No code, no schema, no migration.

### 1. States

Every state is marked either **terminal** (no outgoing transition is ever
allowed) or **non-terminal** (at least one outgoing transition exists).

| State | Terminal? | Meaning |
|---|---|---|
| `PENDING` | non-terminal | Work item accepted, not yet dispatched to a worker. |
| `DISPATCHED` | non-terminal | Handed to a worker; worker has not yet acknowledged. |
| `RUNNING` | non-terminal | Worker acknowledged and is executing the stage. |
| `RETRY_WAIT` | non-terminal | A failed attempt is recorded; waiting for the back-off delay to elapse. |
| `SUCCEEDED` | **terminal** | Stage completed and its result was durably recorded. |
| `FAILED` | **terminal** | Attempts exhausted or a non-retryable error occurred. |
| `CANCELLED` | **terminal** | Operator or upstream cancellation; no further attempts. |

Terminal states: `SUCCEEDED`, `FAILED`, `CANCELLED`. All others are
non-terminal. No transition out of a terminal state is permitted; an attempted
transition out of a terminal state is rejected, not silently ignored.

### 2. Transitions

Every transition below has exactly one defined trigger. Any transition not
listed here is invalid and must be rejected.

| # | From | To | Trigger |
|---|---|---|---|
| T1 | `PENDING` | `DISPATCHED` | Dispatcher selects a worker and records the dispatch. |
| T2 | `PENDING` | `CANCELLED` | Cancellation requested before dispatch. |
| T3 | `DISPATCHED` | `RUNNING` | Worker acknowledgement received. |
| T4 | `DISPATCHED` | `RETRY_WAIT` | Dispatch acknowledgement times out (see §3, `ack_timeout`). |
| T5 | `DISPATCHED` | `CANCELLED` | Cancellation requested before acknowledgement. |
| T6 | `RUNNING` | `SUCCEEDED` | Worker reports success and the result is durably recorded. |
| T7 | `RUNNING` | `RETRY_WAIT` | Worker reports a retryable failure, or the stage execution timeout elapses. |
| T8 | `RUNNING` | `FAILED` | Worker reports a non-retryable failure. |
| T9 | `RUNNING` | `CANCELLED` | Cancellation requested while running. |
| T10 | `RETRY_WAIT` | `DISPATCHED` | Back-off delay has elapsed and the attempt budget is not exhausted. |
| T11 | `RETRY_WAIT` | `FAILED` | Back-off delay has elapsed and the attempt budget is exhausted. |
| T12 | `RETRY_WAIT` | `CANCELLED` | Cancellation requested while waiting. |

Transition guard requirement: any transition whose decision depends on the
current state must be applied as an atomically-guarded conditional update
(`UPDATE ... WHERE id = ? AND state = ?`, or the ORM equivalent). A plain
read-then-save is forbidden, because a concurrent request could otherwise
resurrect work that already reached a terminal state.

### 3. Retry policy (numeric)

- **Attempt budget:** `max_attempts = 3` total attempts per stage (the first
  attempt plus 2 retries). Attempt counter starts at 1 on the first `RUNNING`.
- **Back-off shape:** exponential with full jitter.
  - Base delay `base = 2 s`.
  - Delay before attempt `n` (n = 2, 3): `delay(n) = random_uniform(0, base * 2^(n-2))`.
    - Before attempt 2: uniform in `[0 s, 2 s]`.
    - Before attempt 3: uniform in `[0 s, 4 s]`.
  - The random source must be injectable/seedable; tests supply a fixed seed.
- **Timeouts:** `ack_timeout = 30 s` (T4), `stage_timeout = 600 s` (T7).
- **Exhaustion behaviour:** when attempt 3 fails, the item moves to `FAILED`
  (T11) and is not retried again automatically. `FAILED` is terminal; recovery
  requires an explicit new work item, never an in-place retry.
- **Non-retryable errors:** go straight to `FAILED` (T8) regardless of the
  remaining attempt budget.

### 4. Resume after restart — idempotency per stage

On restart, non-terminal items are re-read from durable storage and resumed from
their recorded state. Each stage must be idempotent under replay:

| Stage (state on resume) | Idempotency requirement |
|---|---|
| `PENDING` | Re-dispatch is safe: dispatch must be keyed by work-item id so a duplicate dispatch is a no-op. |
| `DISPATCHED` | Re-acknowledgement must be tolerated; a second acknowledgement for the same attempt is a no-op, not a second `RUNNING` entry. |
| `RUNNING` | The stage's side effects must be keyed by `(work_item_id, attempt)`; replaying the same attempt must not duplicate its effect. Result recording must be an upsert on that key. |
| `RETRY_WAIT` | The recorded attempt count and next-attempt time are authoritative; resume must not increment the attempt count again. |
| `SUCCEEDED` / `FAILED` / `CANCELLED` | Terminal; resume must never re-open them. Any write attempting to leave a terminal state is rejected. |

### 5. Follow-ups (not in this slice)

- Implementation of the state machine and retry policy: BARCAN-TAG-02.
- Test coverage for transitions, retry exhaustion and resume idempotency:
  BARCAN-TAG-06.
- Persistence schema for the state and attempt counter, if durable storage is
  required: BARCAN-TAG-08 (separate slice, separate migration decision).
