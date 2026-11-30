package com.eneik.factory.orchestration;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;

/**
 * An orchestration run: an ordered list of stages executed under one state machine.
 *
 * <p>A run either completes or fails with a diagnosable reason; it never hangs.</p>
 */
public final class Run {

    private final String id;
    private final List<Stage> stages;
    private RunStatus status = RunStatus.PENDING;
    private String failureReason;

    public Run(String id, List<Stage> stages) {
        this.id = Objects.requireNonNull(id, "id");
        this.stages = new ArrayList<>(Objects.requireNonNull(stages, "stages"));
        if (this.stages.isEmpty()) {
            throw new IllegalArgumentException("a run must have at least one stage");
        }
    }

    public String getId() {
        return id;
    }

    public RunStatus getStatus() {
        return status;
    }

    public String getFailureReason() {
        return failureReason;
    }

    public List<Stage> getStages() {
        return Collections.unmodifiableList(stages);
    }

    public void start() {
        if (status != RunStatus.PENDING) {
            throw new IllegalTransitionException("run:" + id, status.name(), RunStatus.RUNNING.name());
        }
        status = RunStatus.RUNNING;
    }

    public void complete() {
        if (status != RunStatus.RUNNING) {
            throw new IllegalTransitionException("run:" + id, status.name(), RunStatus.COMPLETED.name());
        }
        status = RunStatus.COMPLETED;
    }

    public void fail(String reason) {
        if (status.isTerminal()) {
            throw new IllegalTransitionException("run:" + id, status.name(), RunStatus.FAILED.name());
        }
        status = RunStatus.FAILED;
        this.failureReason = Objects.requireNonNull(reason, "reason");
    }
}
