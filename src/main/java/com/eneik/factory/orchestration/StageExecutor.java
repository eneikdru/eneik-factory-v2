package com.eneik.factory.orchestration;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.function.Supplier;

/**
 * Executes a single stage with a bounded retry budget and records every attempt.
 *
 * <p>The budget is inclusive: a stage with {@code maxAttempts = 3} is tried at most three
 * times. A stage that fails twice and then succeeds yields a successful outcome carrying
 * all three attempts; a stage that exhausts the budget yields a failed outcome whose
 * reason names the stage and the attempt count.
 */
public final class StageExecutor {

    private final int maxAttempts;

    /**
     * @param maxAttempts the retry budget, at least one
     */
    public StageExecutor(int maxAttempts) {
        if (maxAttempts < 1) {
            throw new IllegalArgumentException("maxAttempts must be at least 1, got " + maxAttempts);
        }
        this.maxAttempts = maxAttempts;
    }

    /**
     * Runs {@code action} until it succeeds or the budget is exhausted.
     *
     * @param stageName the rigid stage name used in the failure reason
     * @param action    the stage body; a thrown exception counts as a failed attempt
     * @return the outcome, never {@code null}
     */
    public StageOutcome execute(String stageName, Supplier<Void> action) {
        Objects.requireNonNull(stageName, "stageName must not be null");
        Objects.requireNonNull(action, "action must not be null");
        List<StageOutcome.Attempt> attempts = new ArrayList<>();
        for (int number = 1; number <= maxAttempts; number++) {
            try {
                action.get();
                attempts.add(new StageOutcome.Attempt(number, true, null));
                return new StageOutcome(stageName, attempts, true);
            } catch (RuntimeException failure) {
                attempts.add(new StageOutcome.Attempt(number, false, describe(failure)));
            }
        }
        return new StageOutcome(stageName, attempts, false);
    }

    /**
     * Builds the diagnosable failure reason for an exhausted stage.
     *
     * @param outcome a failed stage outcome
     * @return a reason naming the stage and the attempt count
     */
    public static String failureReason(StageOutcome outcome) {
        if (outcome.succeeded()) {
            throw new IllegalArgumentException("stage " + outcome.stageName() + " did not fail");
        }
        return "stage '" + outcome.stageName() + "' exhausted retry budget after "
                + outcome.attemptCount() + " attempt(s)";
    }

    private static String describe(RuntimeException failure) {
        String message = failure.getMessage();
        return message == null || message.isBlank()
                ? failure.getClass().getSimpleName()
                : failure.getClass().getSimpleName() + ": " + message;
    }
}
