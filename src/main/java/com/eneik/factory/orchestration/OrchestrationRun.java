package com.eneik.factory.orchestration;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * A single orchestration run: an ordered list of stages plus the run state.
 *
 * <p>Run state transitions are guarded by {@link #advance(RunState)}; terminal
 * states are absorbing. When a stage exhausts its retry budget the run fails
 * with a reason naming the stage and the attempt count.
 */
public final class OrchestrationRun {

    private final String runId;
    private final List<StageExecution> stages;
    private RunState state = RunState.PENDING;
    private String failureReason;

    public OrchestrationRun(String runId, List<StageExecution> stages) {
        if (runId == null || runId.isBlank()) {
            throw new IllegalArgumentException("runId must not be blank");
        }
        if (stages == null || stages.isEmpty()) {
            throw new IllegalArgumentException("stages must not be empty");
        }
        this.runId = runId;
        this.stages = new ArrayList<>(stages);
    }

    public String getRunId() {
        return runId;
    }

    public RunState getState() {
        return state;
    }

    public String getFailureReason() {
        return failureReason;
    }

    public List<StageExecution> getStages() {
        return Collections.unmodifiableList(stages);
    }

    /**
     * Advances the run to {@code target}. Rejects any transition out of a
     * terminal state and any transition not in the allowed table.
     */
    public void advance(RunState target) {
        if (state.isTerminal()) {
            throw new IllegalTransitionException("run:" + runId, state.name(), target.name());
        }
        if (!isAllowed(state, target)) {
            throw new IllegalTransitionException("run:" + runId, state.name(), target.name());
        }
        state = target;
    }

    private static boolean isAllowed(RunState from, RunState to) {
        return switch (from) {
            case PENDING -> to == RunState.RUNNING;
            case RUNNING -> to == RunState.COMPLETED || to == RunState.FAILED;
            case COMPLETED, FAILED -> false;
        };
    }

    /**
     * Records an attempt for the stage at {@code stageIndex} and, if the stage
     * exhausts its retry budget, fails the run with a diagnosable reason.
     */
    public StageState recordStageAttempt(int stageIndex, boolean succeeded, String failureReason) {
        if (stageIndex < 0 || stageIndex >= stages.size()) {
            throw new IllegalArgumentException("stageIndex out of range: " + stageIndex);
        }
        StageExecution stage = stages.get(stageIndex);
        StageState newState = stage.recordAttempt(succeeded, failureReason);
        if (newState == StageState.EXHAUSTED) {
            this.failureReason = "stage '" + stage.getStageName() + "' exhausted retry budget after "
                    + stage.getAttemptCount() + " attempt(s)";
            advance(RunState.FAILED);
        }
        return newState;
    }
}
