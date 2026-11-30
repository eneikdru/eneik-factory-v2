package com.eneik.factory.orchestration;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Mutable state of one stage, guarded by the owning {@link OrchestrationEngine}.
 *
 * <p>All transitions go through {@link #transitionTo(StageStatus)} so the
 * legality check and the write happen in one place.</p>
 */
public final class StageState {

    private final String stageId;
    private final int maxAttempts;
    private final List<StageAttempt> attempts = new ArrayList<>();
    private StageStatus status = StageStatus.PENDING;

    public StageState(String stageId, int maxAttempts) {
        if (maxAttempts < 1) {
            throw new IllegalArgumentException("maxAttempts must be >= 1");
        }
        this.stageId = stageId;
        this.maxAttempts = maxAttempts;
    }

    public String getStageId() {
        return stageId;
    }

    public int getMaxAttempts() {
        return maxAttempts;
    }

    public StageStatus getStatus() {
        return status;
    }

    public List<StageAttempt> getAttempts() {
        return Collections.unmodifiableList(attempts);
    }

    public int getAttemptCount() {
        return attempts.size();
    }

    public boolean isRetryBudgetExhausted() {
        return attempts.size() >= maxAttempts;
    }

    /**
     * Applies a legal transition or throws {@link IllegalTransitionException}.
     * The check and the assignment are adjacent, so no partially-applied state
     * can be observed.
     */
    public void transitionTo(StageStatus target) {
        if (!isLegal(status, target)) {
            throw new IllegalTransitionException(stageId, status, target);
        }
        this.status = target;
    }

    public void recordAttempt(StageAttempt attempt) {
        attempts.add(attempt);
    }

    private static boolean isLegal(StageStatus from, StageStatus to) {
        if (from.isTerminal()) {
            return false;
        }
        switch (from) {
            case PENDING:
                return to == StageStatus.RUNNING;
            case RUNNING:
                return to == StageStatus.SUCCEEDED
                        || to == StageStatus.FAILED
                        || to == StageStatus.PENDING;
            default:
                return false;
        }
    }
}
