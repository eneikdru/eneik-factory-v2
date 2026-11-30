package com.eneik.factory.orchestration;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Mutable execution record for a single stage. All state changes go through
 * {@link #recordAttempt(boolean, String)} so the transition table in
 * {@link StageState} is the only place that decides legality.
 */
public final class StageExecution {

    private final String stageName;
    private final RetryPolicy retryPolicy;
    private final List<StageAttempt> attempts = new ArrayList<>();
    private StageState state = StageState.PENDING;

    public StageExecution(String stageName, RetryPolicy retryPolicy) {
        if (stageName == null || stageName.isBlank()) {
            throw new IllegalArgumentException("stageName must not be blank");
        }
        if (retryPolicy == null) {
            throw new IllegalArgumentException("retryPolicy must not be null");
        }
        this.stageName = stageName;
        this.retryPolicy = retryPolicy;
    }

    public String getStageName() {
        return stageName;
    }

    public StageState getState() {
        return state;
    }

    public List<StageAttempt> getAttempts() {
        return Collections.unmodifiableList(attempts);
    }

    public int getAttemptCount() {
        return attempts.size();
    }

    /**
     * Records the outcome of one attempt and advances the stage state.
     *
     * @return the new state after the attempt
     * @throws IllegalTransitionException if the stage is already terminal
     */
    public StageState recordAttempt(boolean succeeded, String failureReason) {
        if (state.isTerminal()) {
            throw new IllegalTransitionException("stage:" + stageName, state.name(), "RUNNING");
        }
        int nextAttemptNumber = attempts.size() + 1;
        attempts.add(new StageAttempt(nextAttemptNumber, succeeded, failureReason));
        if (succeeded) {
            state = StageState.SUCCEEDED;
        } else if (!retryPolicy.allowsAnotherAttempt(attempts.size())) {
            state = StageState.EXHAUSTED;
        } else {
            state = StageState.RUNNING;
        }
        return state;
    }
}
