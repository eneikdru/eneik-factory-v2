package com.eneik.inspector;

import java.time.Instant;
import java.util.Objects;

/**
 * One entry of the retrieval run history listing.
 */
public final class RetrievalRunSummary {

    private final String runId;
    private final Instant createdAt;
    private final int slotCount;

    public RetrievalRunSummary(String runId, Instant createdAt, int slotCount) {
        this.runId = Objects.requireNonNull(runId, "runId");
        this.createdAt = Objects.requireNonNull(createdAt, "createdAt");
        this.slotCount = slotCount;
    }

    public String getRunId() {
        return runId;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public int getSlotCount() {
        return slotCount;
    }
}
