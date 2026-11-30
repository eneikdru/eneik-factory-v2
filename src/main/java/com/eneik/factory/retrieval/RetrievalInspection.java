package com.eneik.factory.retrieval;

import java.util.List;
import java.util.Objects;

/**
 * Read model for a single run's retrieval inspection: the ranked slots plus a
 * human-readable description of the tie-break rule that produced the ordering.
 */
public final class RetrievalInspection {

    private final String runId;
    private final List<RetrievalSlot> slots;
    private final String tieBreak;

    public RetrievalInspection(String runId, List<RetrievalSlot> slots, String tieBreak) {
        this.runId = Objects.requireNonNull(runId, "runId");
        this.slots = List.copyOf(Objects.requireNonNull(slots, "slots"));
        this.tieBreak = Objects.requireNonNull(tieBreak, "tieBreak");
    }

    public String getRunId() {
        return runId;
    }

    public List<RetrievalSlot> getSlots() {
        return slots;
    }

    public String getTieBreak() {
        return tieBreak;
    }
}
