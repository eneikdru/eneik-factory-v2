package com.eneik.factory.orchestration;

import java.util.List;

/**
 * Terminal result of a run. {@code failureReason} names the stage and attempt count
 * when the run failed on retry-budget exhaustion.
 */
public record RunResult(RunState finalState, List<StageAttempt> attempts, String failureReason) {

    public RunResult {
        attempts = List.copyOf(attempts);
    }

    public boolean succeeded() {
        return finalState == RunState.SUCCEEDED;
    }
}
