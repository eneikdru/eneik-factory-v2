package com.eneik.factory.orchestration;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.function.Supplier;

/**
 * Executes one stage under a bounded retry policy.
 *
 * <p>Contract: the returned {@link StageResult} always carries every attempt that was made,
 * in order. A stage that fails twice and then succeeds yields three attempts and a success;
 * a stage that exhausts its budget yields a failure whose reason names the stage and the
 * attempt count. The executor never loops unboundedly: the loop condition is the same
 * {@link RetryPolicy#hasBudgetFor(int)} predicate the exhaustion reason reports.
 */
public final class StageExecutor {

    private final RetryPolicy policy;

    public StageExecutor(RetryPolicy policy) {
        this.policy = Objects.requireNonNull(policy, "policy");
    }

    /**
     * Runs {@code body} until it reports {@link StageOutcome#SUCCEEDED}, it reports
     * {@link StageOutcome#ABORTED}, or the retry budget is exhausted.
     */
    public StageResult execute(String stageId, Supplier<StageOutcome> body) {
        Objects.requireNonNull(stageId, "stageId");
        Objects.requireNonNull(body, "body");

        List<StageAttempt> attempts = new ArrayList<>();
        int attemptNumber = 1;
        while (policy.hasBudgetFor(attemptNumber)) {
            StageOutcome outcome = body.get();
            if (outcome == null) {
                throw new IllegalStateException("stage body returned null outcome for " + stageId);
            }
            attempts.add(new StageAttempt(stageId, attemptNumber, outcome, ""));
            if (outcome == StageOutcome.SUCCEEDED) {
                return StageResult.succeeded(stageId, attempts);
            }
            if (outcome == StageOutcome.ABORTED) {
                return StageResult.failed(
                        stageId,
                        attempts,
                        "stage " + stageId + " aborted after " + attemptNumber + " attempt(s)");
            }
            attemptNumber++;
        }
        return StageResult.failed(
                stageId,
                attempts,
                "stage " + stageId + " exhausted retry budget after " + attempts.size() + " attempt(s)");
    }
}
