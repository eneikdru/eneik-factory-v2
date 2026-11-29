# Internal Delivery Decisions

This file holds delivery decision records produced by the Technical Lead role. Each record is a
handoff note: it fixes semantics that later implementation slices must converge on, and it names
exactly one next owner role. A record is not an implementation plan and grants no scope beyond the
slice that cites it.

---

## DR-001 — Orchestration State Machine and Retry Policy

- **Status:** Accepted (decision record, no code)
- **Owner role:** BARCAN-TAG-09 (Technical Lead)
- **Next owner role:** BARCAN-TAG-02 (Backend Developer)
- **JTBD served:** When implementing orchestration for this epic, the state model and retry policy
  must already be written down, so implementation slices converge on one semantics instead of
  inventing parallel ones.
- **Kano:** Must-Be · **Cynefin:** complicated

### 1. Scope of this record

This record fixes three things and nothing else:

1. the set of orchestration states and the transitions between them;
2. the retry policy in numeric terms;
3. the idempotency requirement attached to each stage for resume-after-restart.

It deliberately does **not** choose a persistence technology, a queue product, a scheduler, or an
API shape. Those are implementation decisions owned by the next role and must be recorded as a
separate decision record if they turn out to be contested.

### 2. States

Every work item is in exactly one state at any time. `Terminal` means no further transition is
possible without creating a new work item.

| State | Terminal | Meaning |
|---|---|---|
| `PENDING` | no | Accepted into the system, not yet claimed by a worker. |
| `CLAIMED` | no | A worker holds a lease on the item; no stage has started. |
| `RUNNING` | no | A stage is executing under an active lease. |
| `RETRY_WAIT` | no | The last attempt failed with a retryable error; waiting for the back-off timer. |
| `SUCCEEDED` | yes | All stages completed; the item's output is final. |
| `FAILED` | yes | Retries exhausted or a non-retryable error occurred; requires human action. |
| `CANCELLED` | yes | Cancelled by an operator before reaching a terminal success/failure. |

Invariant: `SUCCEEDED`, `FAILED` and `CANCELLED` are absorbing. No transition originates from a
terminal state. Any code path that would write a non-terminal state onto a terminal row is a defect.

### 3. Transitions

Every transition below has exactly one trigger. A transition not listed here does not exist and
must not be added silently.

| # | From | To | Trigger |
|---|---|---|---|
| T1 | `PENDING` | `CLAIMED` | A worker atomically claims the item (conditional update on `state = PENDING`). |
| T2 | `CLAIMED` | `RUNNING` | The worker starts the first stage of the item. |
| T3 | `RUNNING` | `SUCCEEDED` | The final stage reports success. |
| T4 | `RUNNING` | `RETRY_WAIT` | A stage reports a retryable error and `attempt < max_attempts`. |
| T5 | `RUNNING` | `FAILED` | A stage reports a non-retryable error, or `attempt = max_attempts` is reached. |
| T6 | `RETRY_WAIT` | `CLAIMED` | The back-off timer expires and a worker re-claims the item. |
| T7 | `PENDING` | `CANCELLED` | An operator cancels the item. |
| T8 | `CLAIMED` | `CANCELLED` | An operator cancels the item before any stage starts. |
| T9 | `RUNNING` | `CANCELLED` | An operator cancels the item; the worker observes the cancellation flag at its next checkpoint. |
| T10 | `RETRY_WAIT` | `CANCELLED` | An operator cancels the item while it waits for back-off. |
| T11 | `CLAIMED` | `PENDING` | The worker's lease expires without any stage starting (crash before work). |
| T12 | `RUNNING` | `PENDING` | The worker's lease expires mid-stage (crash); the item is re-queued for a fresh claim. |

Notes on the table:

- T11 and T12 are the only transitions that move *backwards*. They exist solely to recover from a
  dead worker and must be driven by lease expiry, never by a worker's own request.
- T9 requires the worker to poll a cancellation flag at stage checkpoints; a stage that cannot be
  interrupted must declare itself non-cancellable so T9 is not offered for it.
- Every transition is applied as an atomically-guarded update of the form
  `UPDATE ... WHERE id = ? AND state = <expected_from_state>`. A plain read-then-save is forbidden:
  it leaves a window in which a concurrent request can resurrect a terminal item.

### 4. Retry policy (numeric)

- `max_attempts = 3` per stage. The first execution counts as attempt 1; therefore at most 2 retries
  occur after the initial failure.
- Back-off shape: exponential with full jitter.
  - Base delay `b = 2 s`.
  - Nominal delay for attempt `n` (n = 1, 2): `d(n) = b * 2^(n-1)`, i.e. `2 s` then `4 s`.
  - Applied delay is drawn uniformly from `[0, d(n)]` (full jitter), so the ceiling is `2 s` and
    `4 s` respectively.
  - Total worst-case wall-clock time spent waiting across retries for one stage: `6 s`.
- Retryable vs non-retryable: a stage classifies its own error. Timeouts, transient I/O failures and
  lease loss are retryable; validation failures, contract violations and authorization failures are
  non-retryable and go straight to T5 regardless of remaining attempts.
- Exhaustion behaviour: when attempt 3 fails, the item transitions to `FAILED` (T5) and the failure
  record must carry the stage name, the attempt count (`3`), the last error class, and the last
  error message. `FAILED` is terminal; recovery is a new work item, not a state edit.
- Retry counters are per stage, not per item. A stage that succeeds resets nothing for other stages;
  each stage independently gets its own budget of 3 attempts.

### 5. Resume-after-restart: idempotency per stage

A restart may happen at any point. Each stage must therefore be safe to execute more than once with
the same inputs. The requirement is named per stage, not stated generically:

| Stage | Idempotency requirement |
|---|---|
| `PLAN` | Pure computation over the item's inputs. Re-running must produce the same plan; if it writes a plan artifact, the write is keyed by `(item_id, plan_version)` so a re-run overwrites rather than appends. |
| `EXECUTE` | Every externally visible effect must carry a deterministic idempotency key derived from `(item_id, stage, attempt-independent step index)`. A re-run after a crash must not duplicate an effect that already landed. |
| `VERIFY` | Read-only with respect to the item's output. Re-running is always safe; it must not mutate the artifact it verifies. |
| `RECORD` | Upsert keyed by `item_id`. Writing the same terminal outcome twice must be a no-op, never a second row and never a state regression. |

Cross-cutting rules:

- The idempotency key for `EXECUTE` must **not** include the attempt number. Including it would make
  every retry a new effect, which defeats the purpose.
- On resume, the worker re-reads the item's state and the last completed stage from durable storage;
  it must not trust in-memory progress.
- A resumed item re-enters at `CLAIMED` (via T11/T12), never directly at `RUNNING`.

### 6. How a later contradiction stays visible

Any implementation that needs a state, transition, retry number or idempotency rule different from
this record must change this file in the same pull request. The contradiction then appears as a
diff against this record and is reviewable. An implementation that diverges without touching this
file is, by definition, undocumented drift and must be rejected in review.

### 7. Handoff

**Next owner role: BARCAN-TAG-02 (Backend Developer).**

That role implements the state machine and retry policy exactly as specified in sections 2–5, with
unit tests covering each transition in section 3 and the exhaustion path in section 4. No other role
is unblocked by this record; adjacent concerns (API shape, persistence choice, observability) are
out of scope here and must be raised as their own slices.

### 8. Verification

This record is documentation only. Verification is that the file exists and is well-formed:

```
test -f docs/delivery/Internal.md && grep -q 'DR-001' docs/delivery/Internal.md && echo OK
```

Expected result: `OK`.
