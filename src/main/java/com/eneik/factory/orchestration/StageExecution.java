package com.eneik.factory.orchestration;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;

/**
 * A stage within a run, owning its ordered attempt history and its bounded retry budget.
 */
public final class StageExecution {

    private final String id;
    private final String stageName;
    private final int maxAttempts;
    private final List<StageAttempt> attempts = new ArrayList<>();
    private StageStatus status = StageStatus.PENDING;

    public StageExecution(String id, String stageName, int maxAttempts) {
        if (maxAttempts < 1) {
            throw new IllegalArgumentException("maxAttempts must be >= 1");
        }
        this.id = Objects.requireNonNull(id, "id");
        this.stageName = Objects.requireNonNull(stageName, "stageName");
        this.maxAttempts = maxAttempts;
    }

    public String getId() {
        return id;
    }

    public String getStageName() {
        return stageName;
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
     * Moves the stage to RUNNING. Rejected transitions throw before any mutation.
     */
    public void start() {
        OrchestrationStateMachine.requireStageTransition(status, StageStatus.RUNNING);
        this.status = StageStatus.RUNNING;
    }

    /**
     * Records one attempt and applies the resulting stage status.
     *
     * @return true when the stage succeeded, false when the attempt failed but budget remains
     * @throws IllegalStateException when the retry budget is already exhausted
     */
    public boolean recordAttempt(StageAttempt attempt) {
        Objects.requireNonNull(attempt, "attempt");
        if (status != StageStatus.RUNNING) {
            throw new IllegalTransitionException("stage", String.valueOf(status), "attempt");
        }
        if (isRetryBudgetExhausted()) {
            throw new IllegalStateException(
                    "Retry budget exhausted for stage " + stageName + " after " + attempts.size() + " attempts");
        }
        if (attempt.getAttemptNumber() != attempts.size() + 1) {
            throw new IllegalArgumentException(
                    "Attempt number must be " + (attempts.size() + 1) + " but was " + attempt.getAttemptNumber());
        }
        attempts.add(attempt);
        if (attempt.getOutcome() == AttemptOutcome.SUCCEEDED) {
            OrchestrationStateMachine.requireStageTransition(status, StageStatus.SUCCEEDED);
            this.status = StageStatus.SUCCEEDED;
            return true;
        }
        if (isRetryBudgetExhausted()) {
            OrchestrationStateMachine.requireStageTransition(status, StageStatus.FAILED);
            this.status = StageStatus.FAILED;
        }
        return false;
    }

    /**
     * Diagnosable failure reason naming the stage and the attempt count.
     */
    public String failureReason() {
        return "Stage '" + stageName + "' exhausted retry budget after " + attempts.size()
                + " of " + maxAttempts + " attempts";
    }
}
