package com.eneik.inspector;

import java.time.Instant;
import java.util.List;
import java.util.Objects;

/**
 * A single retrieval run with its ranked slots and the description of the
 * tie-break rule that produced the ordering.
 */
public final class RetrievalRunView {

    private final String runId;
    private final Instant createdAt;
    private final String tieBreakDescription;
    private final List<RetrievalSlotView> slots;

    public RetrievalRunView(
            String runId,
            Instant createdAt,
            String tieBreakDescription,
            List<RetrievalSlotView> slots) {
        this.runId = Objects.requireNonNull(runId, "runId");
        this.createdAt = Objects.requireNonNull(createdAt, "createdAt");
        this.tieBreakDescription = Objects.requireNonNull(tieBreakDescription, "tieBreakDescription");
        this.slots = List.copyOf(Objects.requireNonNull(slots, "slots"));
    }

    public String getRunId() {
        return runId;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public String getTieBreakDescription() {
        return tieBreakDescription;
    }

    public List<RetrievalSlotView> getSlots() {
        return slots;
    }
}
