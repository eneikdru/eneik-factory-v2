package com.eneik.factory.orchestration;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * The orchestration engine: stage execution, bounded retries and candidate selection
 * under one state machine. A run either completes or fails with a diagnosable reason;
 * it never hangs.
 */
public final class OrchestrationEngine {

    private final RunRepository repository;
    private final int maxAttemptsPerStage;

    public OrchestrationEngine(RunRepository repository, int maxAttemptsPerStage) {
        this.repository = Objects.requireNonNull(repository, "repository");
        if (maxAttemptsPerStage < 1) {
            throw new IllegalArgumentException("maxAttemptsPerStage must be >= 1");
        }
        this.maxAttemptsPerStage = maxAttemptsPerStage;
    }

    /**
     * Runs the given stages in order, retrying each up to the configured budget.
     *
     * @return the terminal result, including every recorded attempt
     */
    public RunResult run(String runId, List<String> stages, StageExecutor executor) {
        Objects.requireNonNull(runId, "runId");
        Objects.requireNonNull(stages, "stages");
        Objects.requireNonNull(executor, "executor");

        transition(runId, RunState.PENDING, RunState.RUNNING);

        List<StageAttempt> recorded = new ArrayList<>();
        for (String stage : stages) {
            StageOutcome outcome = null;
            for (int attempt = 1; attempt <= maxAttemptsPerStage; attempt++) {
                outcome = executor.execute(stage, attempt);
                StageAttempt record = new StageAttempt(stage, attempt, outcome.succeeded(), outcome.failureReason());
                repository.recordAttempt(runId, record);
                recorded.add(record);
                if (outcome.succeeded()) {
                    break;
                }
            }
            if (outcome == null || !outcome.succeeded()) {
                String reason = "Stage '" + stage + "' exhausted retry budget after "
                        + maxAttemptsPerStage + " attempt(s)";
                transition(runId, RunState.RUNNING, RunState.FAILED);
                return new RunResult(RunState.FAILED, recorded, reason);
            }
        }

        transition(runId, RunState.RUNNING, RunState.SUCCEEDED);
        return new RunResult(RunState.SUCCEEDED, recorded, null);
    }

    private void transition(String runId, RunState expected, RunState target) {
        if (!expected.canTransitionTo(target)) {
            throw new IllegalTransitionException(expected, target);
        }
        boolean updated = repository.compareAndSetState(runId, expected, target);
        if (!updated) {
            RunState actual = repository.findState(runId).orElse(null);
            throw new IllegalTransitionException(actual == null ? expected : actual, target);
        }
    }
}
