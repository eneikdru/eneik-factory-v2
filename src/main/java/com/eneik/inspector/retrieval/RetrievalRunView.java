package com.eneik.inspector.retrieval;

import java.util.List;
import java.util.Objects;

/**
 * Ranked retrieval result for a single run, as exposed by the inspection API.
 */
public final class RetrievalRunView {

    private final String runId;
    private final String tieBreakDescription;
    private final List<RetrievalSlotView> slots;

    public RetrievalRunView(String runId, String tieBreakDescription, List<RetrievalSlotView> slots) {
        this.runId = Objects.requireNonNull(runId, "runId");
        this.tieBreakDescription = Objects.requireNonNull(tieBreakDescription, "tieBreakDescription");
        this.slots = List.copyOf(Objects.requireNonNull(slots, "slots"));
    }

    public String getRunId() {
        return runId;
    }

    public String getTieBreakDescription() {
        return tieBreakDescription;
    }

    public List<RetrievalSlotView> getSlots() {
        return slots;
    }
}
