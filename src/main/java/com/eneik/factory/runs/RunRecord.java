package com.eneik.factory.runs;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/** Persisted state of a run, including its optimistic-lock version. */
public record RunRecord(
        UUID id,
        RunStatus status,
        String currentStage,
        Instant lastHeartbeat,
        String failureReason,
        Instant createdAt,
        Instant updatedAt,
        long version) {

    public RunRecord {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(status, "status");
        Objects.requireNonNull(lastHeartbeat, "lastHeartbeat");
        Objects.requireNonNull(createdAt, "createdAt");
        Objects.requireNonNull(updatedAt, "updatedAt");
    }
}
