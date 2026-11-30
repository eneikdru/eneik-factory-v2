package com.eneik.factory.evidence;

import java.time.Instant;
import java.util.Objects;

/**
 * Immutable value type describing one stored pool dispatch attempt.
 *
 * <p>Mirrors the {@code evidence_dispatch_attempt} table. Deliberately free of
 * any persistence-framework annotations so the module compiles against the
 * project's existing dependency set; mapping to the table is the job of the
 * storage layer, not of this record.</p>
 */
public record DispatchAttempt(
        String attemptId,
        String taskIdentity,
        String workerId,
        String configVersion,
        int attemptNo,
        Instant startedAt,
        Instant finishedAt,
        Long durationMillis,
        Outcome outcome) {

    /** Terminal outcome of a single dispatch attempt. */
    public enum Outcome {
        SUCCEEDED,
        FAILED,
        REQUEUED
    }

    public DispatchAttempt {
        Objects.requireNonNull(attemptId, "attemptId");
        Objects.requireNonNull(taskIdentity, "taskIdentity");
        Objects.requireNonNull(workerId, "workerId");
        Objects.requireNonNull(configVersion, "configVersion");
        Objects.requireNonNull(startedAt, "startedAt");
        Objects.requireNonNull(outcome, "outcome");
        if (attemptNo < 1) {
            throw new IllegalArgumentException("attemptNo must be >= 1, was " + attemptNo);
        }
        if (durationMillis != null && durationMillis < 0L) {
            throw new IllegalArgumentException("durationMillis must be >= 0, was " + durationMillis);
        }
        if (finishedAt != null && finishedAt.isBefore(startedAt)) {
            throw new IllegalArgumentException("finishedAt must not precede startedAt");
        }
    }
}
