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

## Verification contract

A green `mvn test` run is the acceptance signal for this contract. The following
invariants are asserted by the test suite and must hold for any repair:

1. **Migration resources exist on the classpath.** Every migration referenced by a
   schema test must be present under `src/main/resources/db/migration/` with the exact
   filename the test reads. A test that names a migration which does not exist is a
   build defect, not a flaky test.
2. **One weighting formula.** `EffectiveWeightCalculator` is the only place a weight is
   clamped; no second formula may be introduced to make a test pass.
3. **Atomic status writes.** `RunStore.transitionStatus` and `markStalled` use
   `UPDATE ... WHERE id = ? AND status = ?`; a read-then-save is forbidden.
4. **Deterministic time and ids.** `StageRunner` takes an injected `Clock` and id
   supplier; tests supply fixed values so attempt ordering is reproducible.

Any repair that changes a test assertion must first show the assertion contradicts one
of the invariants above; otherwise the production code is what gets fixed.
