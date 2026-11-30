# ADR-002: Orchestration Runtime Contract

## Status
Accepted (initial slice).

## Context
The orchestration engine must execute stages, retry them within a bounded budget, and
select the next candidate work item deterministically. Runs must either complete or fail
with a diagnosable reason, and must never hang.

## Decision

### 1. State machine is the only transition authority
`RunStatus` and `StageStatus` transitions are declared in exactly one place
(`OrchestrationStateMachine`). Any transition not declared there is rejected with
`IllegalTransitionException` **before** any persistence call is made. No state is written
for a rejected transition.

### 2. Bounded retries, recorded per attempt
Each stage execution owns an ordered list of `StageAttempt` records. An attempt is
recorded for every try, including the successful one. A stage succeeds when an attempt
succeeds within `maxAttempts`. When the budget is exhausted the run fails with a reason
naming the stage and the attempt count.

### 3. Atomic status writes
Status changes are applied with a conditional update
(`UPDATE ... WHERE id = ? AND status = ?`). A read-then-save is forbidden: it leaves a
window in which a concurrent request can change the row, resurrecting finished work.

### 4. One weighting formula
Candidate ordering uses the single shared `effective_weight` function
(`EffectiveWeight`). T3 base 5.0 / ceiling 8.0, T2 base 2.5 / ceiling 4.0,
T1 base 1.0 / hard ceiling 1.5. No second weighting formula may exist in the codebase.

### 5. Determinism
Clock and retry policy are injected. Tests supply a fixed clock so attempt timestamps
and ordering assertions are reproducible.

## Consequences
- Illegal transitions are cheap and side-effect free.
- Retry history is fully reconstructable from persisted attempts.
- Weight tuning happens in one file, so ranking cannot drift between call sites.
