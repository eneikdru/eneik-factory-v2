package com.eneik.factory.retrieval;

import java.util.Collections;
import java.util.List;
import java.util.Objects;

/**
 * Ranked retrieval result for a single orchestration run.
 */
public final class RunRetrievalView {

    private final String runId;
    private final String tieBreakDescription;
    private final List<RetrievalSlotView> slots;

    public RunRetrievalView(String runId, String tieBreakDescription, List<RetrievalSlotView> slots) {
        this.runId = Objects.requireNonNull(runId, "runId");
        this.tieBreakDescription = Objects.requireNonNull(tieBreakDescription, "tieBreakDescription");
        this.slots = Collections.unmodifiableList(Objects.requireNonNull(slots, "slots"));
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
