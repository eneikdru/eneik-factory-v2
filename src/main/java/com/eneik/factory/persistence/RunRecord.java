package com.eneik.factory.persistence;

import java.time.Instant;
import java.util.Objects;

/** Snapshot of a persisted run row, including the optimistic-locking version. */
public final class RunRecord {

    private final String id;
    private final RunStatus status;
    private final String currentStage;
    private final String lastSuccessStage;
    private final String stallReason;
    private final long version;
    private final Instant heartbeatAt;

    public RunRecord(
            String id,
            RunStatus status,
            String currentStage,
            String lastSuccessStage,
            String stallReason,
            long version,
            Instant heartbeatAt) {
        this.id = Objects.requireNonNull(id, "id");
        this.status = Objects.requireNonNull(status, "status");
        this.currentStage = currentStage;
        this.lastSuccessStage = lastSuccessStage;
        this.stallReason = stallReason;
        this.version = version;
        this.heartbeatAt = heartbeatAt;
    }

    public String id() {
        return id;
    }

    public RunStatus status() {
        return status;
    }

    public String currentStage() {
        return currentStage;
    }

    public String lastSuccessStage() {
        return lastSuccessStage;
    }

    public String stallReason() {
        return stallReason;
    }

    public long version() {
        return version;
    }

    public Instant heartbeatAt() {
        return heartbeatAt;
    }
}
