package com.eneik.factory.data;

import java.time.Instant;
import java.util.Objects;

/** Run-level bookkeeping row: last successful stage, heartbeat, terminal status. */
public final class RunState {

    public enum Status {
        RUNNING,
        FAILED,
        COMPLETED
    }

    private final String runId;
    private final String lastSuccessStage;
    private final Instant lastHeartbeatAt;
    private final Status status;
    private final String failureReason;
    private final long version;

    public RunState(
            String runId,
            String lastSuccessStage,
            Instant lastHeartbeatAt,
            Status status,
            String failureReason,
            long version) {
        this.runId = Objects.requireNonNull(runId, "runId");
        this.lastSuccessStage = lastSuccessStage;
        this.lastHeartbeatAt = Objects.requireNonNull(lastHeartbeatAt, "lastHeartbeatAt");
        this.status = Objects.requireNonNull(status, "status");
        this.failureReason = failureReason;
        this.version = version;
    }

    public String runId() {
        return runId;
    }

    public String lastSuccessStage() {
        return lastSuccessStage;
    }

    public Instant lastHeartbeatAt() {
        return lastHeartbeatAt;
    }

    public Status status() {
        return status;
    }

    public String failureReason() {
        return failureReason;
    }

    public long version() {
        return version;
    }
}
