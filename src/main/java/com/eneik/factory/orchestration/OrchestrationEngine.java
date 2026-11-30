package com.eneik.factory.orchestration;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * Orchestration engine: drives stages through a bounded-retry state machine and
 * selects the next candidate work item using the single shared
 * {@link WeightPolicy#effectiveWeight} function.
 *
 * <p>Invariants:
 * <ul>
 *   <li>Every attempt (success or failure) is recorded on the stage.</li>
 *   <li>A stage that exhausts its retry budget fails the run with a reason
 *       naming the stage and attempt count.</li>
 *   <li>Illegal transitions are rejected with {@link IllegalTransitionException}
 *       before any state is persisted.</li>
 * </ul>
 */
public final class OrchestrationEngine {

    /**
     * Functional interface for executing a single stage attempt. Returns true
     * on success, false on failure. Implementations must be deterministic for
     * a given attempt number so tests can seed them.
     */
    public interface StageExecutor {
        boolean execute(String stageName, int attemptNumber);
    }

    private final List<Stage> stages = new ArrayList<>();
    private RunStatus runStatus = RunStatus.RUNNING;
    private String failureReason;

    public void addStage(Stage stage) {
        if (runStatus.isTerminal()) {
            throw new IllegalTransitionException("run", runStatus.name(), "addStage");
        }
        stages.add(stage);
    }

    public RunStatus getRunStatus() {
        return runStatus;
    }

    public String getFailureReason() {
        return failureReason;
    }

    public List<Stage> getStages() {
        return new ArrayList<>(stages);
    }

    /**
     * Runs all stages in order. Each stage is retried up to its maxAttempts.
     * On the first stage that exhausts its budget, the run fails with a reason
     * naming the stage and attempt count.
     */
    public void run(StageExecutor executor) {
        if (runStatus.isTerminal()) {
            throw new IllegalTransitionException("run", runStatus.name(), "run");
        }
        for (Stage stage : stages) {
            if (stage.getStatus().isTerminal()) {
                continue;
            }
            boolean stageSucceeded = executeStage(stage, executor);
            if (!stageSucceeded) {
                runStatus = RunStatus.FAILED;
                failureReason = "stage '" + stage.getName() + "' exhausted retry budget after "
                        + stage.getAttemptCount() + " attempt(s)";
                return;
            }
        }
        runStatus = RunStatus.COMPLETED;
    }

    private boolean executeStage(Stage stage, StageExecutor executor) {
        transitionStage(stage, StageStatus.RUNNING);
        while (stage.getAttemptCount() < stage.getMaxAttempts()) {
            int attemptNumber = stage.getAttemptCount() + 1;
            boolean success = executor.execute(stage.getName(), attemptNumber);
            stage.recordAttempt(new StageAttempt(attemptNumber, success, success ? null : "attempt failed"));
            if (success) {
                transitionStage(stage, StageStatus.SUCCEEDED);
                return true;
            }
        }
        transitionStage(stage, StageStatus.FAILED);
        return false;
    }

    /**
     * Applies a stage transition, rejecting illegal ones before mutating state.
     */
    public void transitionStage(Stage stage, StageStatus target) {
        StageStatus current = stage.getStatus();
        if (current.isTerminal()) {
            throw new IllegalTransitionException("stage '" + stage.getName() + "'", current.name(), target.name());
        }
        if (current == StageStatus.PENDING && target != StageStatus.RUNNING) {
            throw new IllegalTransitionException("stage '" + stage.getName() + "'", current.name(), target.name());
        }
        if (current == StageStatus.RUNNING && target != StageStatus.SUCCEEDED && target != StageStatus.FAILED) {
            throw new IllegalTransitionException("stage '" + stage.getName() + "'", current.name(), target.name());
        }
        stage.setStatus(target);
    }

    /**
     * Selects the next candidate work item by descending effective weight,
     * using the single shared {@link WeightPolicy#effectiveWeight} function.
     * Ties are broken by id for determinism.
     */
    public static WorkItem selectNext(List<WorkItem> candidates) {
        if (candidates == null || candidates.isEmpty()) {
            return null;
        }
        List<WorkItem> sorted = new ArrayList<>(candidates);
        sorted.sort(Comparator
                .comparingDouble(WeightPolicy::effectiveWeight)
                .reversed()
                .thenComparing(WorkItem::getId));
        return sorted.get(0);
    }
}
