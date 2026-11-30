package com.eneik.factory.orchestration;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Bounded-retry stage state machine plus candidate selection.
 *
 * <p>A run either completes or fails with a diagnosable reason naming the
 * stage and the attempt count. It never hangs: every stage has a finite
 * attempt budget and every transition is checked.</p>
 */
public final class OrchestrationEngine {

    private final Map<String, StageState> stages = new LinkedHashMap<>();

    public void addStage(String stageId, int maxAttempts) {
        Objects.requireNonNull(stageId, "stageId");
        if (stages.containsKey(stageId)) {
            throw new IllegalArgumentException("Duplicate stage id: " + stageId);
        }
        stages.put(stageId, new StageState(stageId, maxAttempts));
    }

    public StageState getStage(String stageId) {
        StageState state = stages.get(stageId);
        if (state == null) {
            throw new IllegalArgumentException("Unknown stage: " + stageId);
        }
        return state;
    }

    /**
     * Records the outcome of one attempt at a stage and advances the state
     * machine accordingly.
     *
     * @param stageId the stage being attempted
     * @param succeeded whether this attempt succeeded
     * @param failureReason reason for failure, required when {@code succeeded} is false
     * @return the resulting stage status
     */
    public StageStatus recordAttempt(String stageId, boolean succeeded, String failureReason) {
        StageState state = getStage(stageId);
        if (state.getStatus().isTerminal()) {
            throw new IllegalTransitionException(stageId, state.getStatus(), StageStatus.RUNNING);
        }
        if (state.getStatus() == StageStatus.PENDING) {
            state.transitionTo(StageStatus.RUNNING);
        }

        int attemptNumber = state.getAttemptCount() + 1;
        if (succeeded) {
            state.recordAttempt(StageAttempt.success(attemptNumber));
            state.transitionTo(StageStatus.SUCCEEDED);
            return StageStatus.SUCCEEDED;
        }

        state.recordAttempt(StageAttempt.failure(attemptNumber, failureReason));
        if (state.isRetryBudgetExhausted()) {
            state.transitionTo(StageStatus.FAILED);
            return StageStatus.FAILED;
        }
        state.transitionTo(StageStatus.PENDING);
        return StageStatus.PENDING;
    }

    /**
     * Returns the diagnosable failure reason for a failed stage, naming the
     * stage and the attempt count.
     */
    public String failureReason(String stageId) {
        StageState state = getStage(stageId);
        if (state.getStatus() != StageStatus.FAILED) {
            throw new IllegalStateException("Stage '" + stageId + "' has not failed");
        }
        return "Stage '" + stageId + "' failed after " + state.getAttemptCount() + " attempts";
    }

    /**
     * Selects the next candidate using the shared effective_weight function.
     * Ties are broken by candidate id so the ordering is deterministic.
     */
    public Candidate selectNext(List<Candidate> candidates) {
        List<Candidate> copy = new ArrayList<>(candidates);
        copy.sort(Comparator
                .comparingDouble(Candidate::effectiveWeight).reversed()
                .thenComparing(Candidate::getId));
        return copy.isEmpty() ? null : copy.get(0);
    }
}
