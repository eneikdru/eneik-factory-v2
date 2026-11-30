package com.eneik.factory.orchestration;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * A single orchestration run: stage execution, retries and terminal outcome under one state
 * machine (ADR-003).
 *
 * <p>Every transition is guarded by {@link RunState#canTransitionTo(RunState)} before any state
 * is mutated, so an illegal transition throws {@link IllegalTransitionException} and leaves the
 * run untouched.
 */
public final class OrchestrationRun {

    private final String id;
    private final RetryPolicy retryPolicy;
    private final List<StageAttempt> attempts = new ArrayList<>();

    private RunState state = RunState.PENDING;
    private FailureReason failureReason;

    public OrchestrationRun(String id, RetryPolicy retryPolicy) {
        if (id == null || id.isEmpty()) {
            throw new IllegalArgumentException("id must not be empty");
        }
        if (retryPolicy == null) {
            throw new IllegalArgumentException("retryPolicy must not be null");
        }
        this.id = id;
        this.retryPolicy = retryPolicy;
    }

    public String getId() {
        return id;
    }

    public RunState getState() {
        return state;
    }

    public FailureReason getFailureReason() {
        return failureReason;
    }

    public List<StageAttempt> getAttempts() {
        return Collections.unmodifiableList(attempts);
    }

    /**
     * Applies a transition, rejecting illegal ones with a typed error before any state change.
     */
    public void transitionTo(RunState target) {
        if (!state.canTransitionTo(target)) {
            throw new IllegalTransitionException(state, target);
        }
        this.state = target;
    }

    /**
     * Records a stage attempt and advances the run according to the retry policy.
     *
     * @param stageName the stage being executed
     * @param succeeded whether this attempt succeeded
     * @return the recorded attempt
     */
    public StageAttempt recordAttempt(String stageName, boolean succeeded) {
        if (state.isTerminal()) {
            throw new IllegalTransitionException(state, state);
        }
        if (state == RunState.PENDING) {
            transitionTo(RunState.RUNNING);
        }

        int attemptNumber = countAttempts(stageName) + 1;
        StageAttempt attempt = new StageAttempt(stageName, attemptNumber, succeeded);
        attempts.add(attempt);

        if (succeeded) {
            return attempt;
        }

        if (!retryPolicy.allowsAnotherAttempt(attemptNumber)) {
            this.failureReason = new FailureReason(stageName, attemptNumber);
            transitionTo(RunState.FAILED);
        }
        return attempt;
    }

    /**
     * Marks the run as succeeded. Only legal from RUNNING.
     */
    public void succeed() {
        transitionTo(RunState.SUCCEEDED);
    }

    private int countAttempts(String stageName) {
        int count = 0;
        for (StageAttempt attempt : attempts) {
            if (attempt.getStageName().equals(stageName)) {
                count++;
            }
        }
        return count;
    }
}
