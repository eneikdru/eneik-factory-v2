package com.eneik.retrieval.audit;

import java.time.Instant;
import java.util.Collections;
import java.util.List;
import java.util.Objects;

/**
 * Immutable audit record of a single retrieval run.
 *
 * <p>A run is either {@link Status#OK} or {@link Status#DEGRADED}. A degraded
 * run records the id of the slot whose load failed, but is still persisted so
 * that calibration has evidence of the failure rather than a silent gap.</p>
 */
public final class RetrievalRunRecord {

    public enum Status {
        OK,
        DEGRADED
    }

    private final String runId;
    private final String queryText;
    private final String tieBreak;
    private final Status status;
    private final String failedSlotId;
    private final Instant createdAt;
    private final List<RetrievalSelection> selections;

    public RetrievalRunRecord(
            String runId,
            String queryText,
            String tieBreak,
            Status status,
            String failedSlotId,
            Instant createdAt,
            List<RetrievalSelection> selections) {
        this.runId = Objects.requireNonNull(runId, "runId");
        this.queryText = Objects.requireNonNull(queryText, "queryText");
        this.tieBreak = Objects.requireNonNull(tieBreak, "tieBreak");
        this.status = Objects.requireNonNull(status, "status");
        this.createdAt = Objects.requireNonNull(createdAt, "createdAt");
        this.selections = Collections.unmodifiableList(
                Objects.requireNonNull(selections, "selections"));
        if (status == Status.DEGRADED && (failedSlotId == null || failedSlotId.isEmpty())) {
            throw new IllegalArgumentException("a DEGRADED run must record the failed slot id");
        }
        if (status == Status.OK && failedSlotId != null) {
            throw new IllegalArgumentException("an OK run must not record a failed slot id");
        }
        this.failedSlotId = failedSlotId;
    }

    public String runId() {
        return runId;
    }

    public String queryText() {
        return queryText;
    }

    public String tieBreak() {
        return tieBreak;
    }

    public Status status() {
        return status;
    }

    public String failedSlotId() {
        return failedSlotId;
    }

    public Instant createdAt() {
        return createdAt;
    }

    public List<RetrievalSelection> selections() {
        return selections;
    }
}
