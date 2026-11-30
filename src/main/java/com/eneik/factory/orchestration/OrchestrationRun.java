package com.eneik.factory.orchestration;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * A run under one state machine: stages execute in order, each with a bounded retry
 * budget. A run either completes or fails with a diagnosable reason naming the stage
 * and attempt count; it never hangs.
 */
public final class OrchestrationRun {

    private final String id;
    private final List<Stage> stages;
    private RunStatus status = RunStatus.PENDING;
    private String failureReason;

    public OrchestrationRun(String id, List<Stage> stages) {
        if (id == null || id.isBlank()) {
            throw new IllegalArgumentException("id must not be blank");
        }
        if (stages == null || stages.isEmpty()) {
            throw new IllegalArgumentException("stages must not be empty");
        }
        this.id = id;
        this.stages = new ArrayList<>(stages);
    }

    public String id() {
        return id;
    }

    public RunStatus status() {
        return status;
    }

    public Optional<String> failureReason() {
        return Optional.ofNullable(failureReason);
    }

    public List<Stage> stages() {
        return Collections.unmodifiableList(stages);
    }

    /**
     * Executes the run to a terminal state using the supplied stage executor.
     *
     * <p>Each stage is retried until it succeeds or its budget is exhausted. On
     * exhaustion the run fails with a reason naming the stage and attempt count.
     *
     * @throws IllegalTransitionException if the run is already terminal
     */
    public void execute(StageExecutor executor) {
        Objects.requireNonNull(executor, "executor");
        if (status == RunStatus.SUCCEEDED || status == RunStatus.FAILED) {
            throw new IllegalTransitionException("run " + id, status.name(), RunStatus.RUNNING.name());
        }
        status = RunStatus.RUNNING;
        for (Stage stage : stages) {
            while (stage.status() != StageStatus.SUCCEEDED) {
                if (stage.budgetExhausted()) {
                    status = RunStatus.FAILED;
                    failureReason = "stage '" + stage.name() + "' exhausted retry budget after "
                            + stage.attemptCount() + " attempt(s)";
                    return;
                }
                stage.markRunning();
                boolean ok = executor.run(stage.name(), stage.attemptCount() + 1);
                stage.recordAttempt(ok, ok ? "succeeded" : "failed");
            }
        }
        status = RunStatus.SUCCEEDED;
    }

    /** Functional stage executor; returns true when the attempt succeeded. */
    @FunctionalInterface
    public interface StageExecutor {
        boolean run(String stageName, int attemptNumber);
    }
}
