package com.eneik.factory.run;

import java.time.Instant;
import java.util.Objects;

/**
 * Durable state of a run. {@code version} is the optimistic-concurrency token.
 */
public record RunRecord(
        String id,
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
        Objects.requireNonNull(createdAt, "createdAt");
        Objects.requireNonNull(updatedAt, "updatedAt");
    }
}
