package com.eneik.factory.orchestration;

import java.util.Objects;

/**
 * A run of the orchestration engine. Either completes or fails with a diagnosable reason.
 */
public final class OrchestrationRun {

    private final String id;
    private RunStatus status = RunStatus.PENDING;
    private String failureReason;

    public OrchestrationRun(String id) {
        this.id = Objects.requireNonNull(id, "id");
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

    public void start() {
        OrchestrationStateMachine.requireRunTransition(status, RunStatus.RUNNING);
        this.status = RunStatus.RUNNING;
    }

    public void complete() {
        OrchestrationStateMachine.requireRunTransition(status, RunStatus.COMPLETED);
        this.status = RunStatus.COMPLETED;
    }

    public void fail(String reason) {
        OrchestrationStateMachine.requireRunTransition(status, RunStatus.FAILED);
        this.status = RunStatus.FAILED;
        this.failureReason = reason;
    }
}
