# ADR-003: Orchestration State Machine with Bounded Retries

## Status
Accepted

## Context
The orchestration engine must execute stages, retry failed stages within a bounded budget, and select the next candidate work item. Runs must either complete or fail with a diagnosable reason and must never hang. The prior slice had no written contract, so implementations diverged.

## Decision

### 1. Run lifecycle
A run is a finite state machine over the states:

- `PENDING` — created, not yet started.
- `RUNNING` — at least one stage is executing.
- `SUCCEEDED` — terminal; every stage completed within policy.
- `FAILED` — terminal; a stage exhausted its retry budget.

Legal transitions:

| From | To | Trigger |
|---|---|---|
| PENDING | RUNNING | first stage starts |
| RUNNING | RUNNING | stage attempt recorded |
| RUNNING | SUCCEEDED | last stage succeeds |
| RUNNING | FAILED | a stage exhausts its retry budget |

Any other transition is illegal. An illegal transition is rejected with a typed error (`IllegalTransitionException`) and **no state is persisted** — the guard runs before any write.

### 2. Stage attempts
Each stage attempt is recorded as an immutable `StageAttempt(stageName, attemptNumber, outcome)`. Attempt numbers are 1-based and contiguous. A stage that fails twice and then succeeds within policy records three attempts and the run continues.

### 3. Retry budget
A `RetryPolicy` supplies `maxAttempts` (inclusive). When `attemptNumber == maxAttempts` and the attempt fails, the stage is exhausted: the run transitions to `FAILED` with a `FailureReason` naming the stage and the attempt count. The policy is injected, never read from a clock or a random source.

### 4. Candidate selection
Candidates are ordered by the single shared function `EffectiveWeight.of(candidate)`. No second weighting formula may exist in the codebase; any new ordering must call this function. Ties are broken by candidate id (ascending) so ordering is total and deterministic.

### 5. Concurrency
State transitions are guarded atomically: the guard checks the current state and the write is conditional on that same state (`UPDATE ... WHERE id = ? AND status = ?` semantics). A plain read-then-save is forbidden.

## Consequences
- Runs terminate in a terminal state or fail with a diagnosable reason.
- Retry behaviour is reproducible because the policy is injected.
- Candidate ordering has exactly one definition, so ranking cannot drift between call sites.
