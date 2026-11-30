package com.eneik.factory.v2.orchestration;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;

/**
 * Outcome of an orchestration run.
 *
 * <p>A run either completes or fails with a diagnosable reason; it never hangs.
 * The failure reason names the stage and the attempt count that exhausted the
 * retry budget.
 */
public final class RunResult {

    private final RunState state;
    private final List<StageAttempt> attempts;
    private final String failureReason;

    private RunResult(RunState state, List<StageAttempt> attempts, String failureReason) {
        this.state = Objects.requireNonNull(state, "state must not be null");
        this.attempts = Collections.unmodifiableList(new ArrayList<>(attempts));
        this.failureReason = failureReason;
    }

    public static RunResult succeeded(List<StageAttempt> attempts) {
        return new RunResult(RunState.SUCCEEDED, attempts, null);
    }

    public static RunResult failed(List<StageAttempt> attempts, String failureReason) {
        Objects.requireNonNull(failureReason, "failureReason must not be null");
        return new RunResult(RunState.FAILED, attempts, failureReason);
    }

    public RunState state() {
        return state;
    }

    public List<StageAttempt> attempts() {
        return attempts;
    }

    public String failureReason() {
        return failureReason;
    }
}
