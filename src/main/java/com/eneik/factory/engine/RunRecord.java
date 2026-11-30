package com.eneik.factory.engine;

import java.util.EnumSet;
import java.util.Set;

/**
 * Mutable in-memory projection of a persisted run. The persistence layer is
 * responsible for the atomic compare-and-set on {@link #getState()}; this class
 * only carries data.
 */
public final class RunRecord {

    private final String runId;
    private RunState state;
    private int attempts;
    private final Set<Stage> completedStages = EnumSet.noneOf(Stage.class);
    private long lastHeartbeatMillis;

    public RunRecord(String runId, RunState state, long lastHeartbeatMillis) {
        this.runId = runId;
        this.state = state;
        this.lastHeartbeatMillis = lastHeartbeatMillis;
    }

    public String getRunId() {
        return runId;
    }

    public RunState getState() {
        return state;
    }

    public void setState(RunState state) {
        this.state = state;
    }

    public int getAttempts() {
        return attempts;
    }

    public void setAttempts(int attempts) {
        this.attempts = attempts;
    }

    public Set<Stage> getCompletedStages() {
        return completedStages;
    }

    public long getLastHeartbeatMillis() {
        return lastHeartbeatMillis;
    }

    public void setLastHeartbeatMillis(long lastHeartbeatMillis) {
        this.lastHeartbeatMillis = lastHeartbeatMillis;
    }

    /** First stage not yet recorded as completed, or {@code null} when all are done. */
    public Stage nextStage() {
        for (Stage stage : Stage.values()) {
            if (!completedStages.contains(stage)) {
                return stage;
            }
        }
        return null;
    }
}
