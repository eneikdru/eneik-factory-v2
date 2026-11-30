package com.eneik.factory.v2.orchestration;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * The orchestration engine: stage execution, bounded retries and candidate
 * selection under one state machine.
 *
 * <p>Guarantees:
 * <ul>
 *   <li>Every attempt of every stage is recorded, including failed ones.</li>
 *   <li>A stage is attempted at most {@code maxAttempts} times; exhausting the
 *       budget fails the run with a reason naming the stage and attempt count.</li>
 *   <li>Terminal run states are absorbing; an illegal transition is rejected with
 *       {@link IllegalTransitionException} before any state is mutated.</li>
 *   <li>The engine never hangs: the retry loop is bounded by construction.</li>
 * </ul>
 */
public final class OrchestrationEngine {

    private final int maxAttempts;
    private final CandidateSelector candidateSelector;

    public OrchestrationEngine(int maxAttempts, CandidateSelector candidateSelector) {
        if (maxAttempts < 1) {
            throw new IllegalArgumentException("maxAttempts must be >= 1: " + maxAttempts);
        }
        this.maxAttempts = maxAttempts;
        this.candidateSelector = Objects.requireNonNull(candidateSelector, "candidateSelector must not be null");
    }

    /**
     * Executes a single named stage with bounded retries.
     *
     * @param stageName the rigid name of the stage
     * @param stage     the stage to execute
     * @return the run result, never {@code null}
     */
    public RunResult executeStage(String stageName, Stage stage) {
        Objects.requireNonNull(stageName, "stageName must not be null");
        Objects.requireNonNull(stage, "stage must not be null");

        List<StageAttempt> attempts = new ArrayList<>();
        String lastFailure = null;

        for (int attemptNumber = 1; attemptNumber <= maxAttempts; attemptNumber++) {
            try {
                stage.execute();
                attempts.add(new StageAttempt(stageName, attemptNumber, true, null));
                return RunResult.succeeded(attempts);
            } catch (StageFailureException failure) {
                lastFailure = failure.getMessage();
                attempts.add(new StageAttempt(stageName, attemptNumber, false, lastFailure));
            }
        }

        String reason = "stage '" + stageName + "' exhausted retry budget after "
                + maxAttempts + " attempt(s); last failure: " + lastFailure;
        return RunResult.failed(attempts, reason);
    }

    /**
     * Selects the next candidate work item using the shared effective_weight
     * function.
     *
     * @param candidates the candidate pool
     * @return the selected candidate, or {@code null} when the pool is empty
     */
    public Candidate selectNext(List<Candidate> candidates) {
        return candidateSelector.selectNext(candidates).orElse(null);
    }

    /**
     * Applies a run-state transition, rejecting illegal ones before mutating.
     *
     * @param from the current state
     * @param to   the requested state
     * @return the new state
     * @throws IllegalTransitionException when the transition is not legal
     */
    public RunState transition(RunState from, RunState to) {
        Objects.requireNonNull(from, "from must not be null");
        Objects.requireNonNull(to, "to must not be null");

        if (from.isTerminal()) {
            throw new IllegalTransitionException(from, to);
        }
        boolean legal;
        switch (from) {
            case PENDING:
                legal = to == RunState.RUNNING || to == RunState.FAILED;
                break;
            case RUNNING:
                legal = to == RunState.SUCCEEDED || to == RunState.FAILED;
                break;
            default:
                legal = false;
                break;
        }
        if (!legal) {
            throw new IllegalTransitionException(from, to);
        }
        return to;
    }
}
