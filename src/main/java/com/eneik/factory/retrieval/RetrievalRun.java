package com.eneik.factory.retrieval;

import java.time.Instant;
import java.util.List;
import java.util.Objects;

/**
 * An immutable retrieval run: the ranked slots produced for one query plus the
 * description of how ties between equal effective weights were broken.
 */
public final class RetrievalRun {

    private final String runId;
    private final Instant rankedAt;
    private final String tieBreakDescription;
    private final List<RankedSlot> slots;

    public RetrievalRun(String runId, Instant rankedAt, String tieBreakDescription, List<RankedSlot> slots) {
        this.runId = Objects.requireNonNull(runId, "runId");
        this.rankedAt = Objects.requireNonNull(rankedAt, "rankedAt");
        this.tieBreakDescription = Objects.requireNonNull(tieBreakDescription, "tieBreakDescription");
        this.slots = List.copyOf(Objects.requireNonNull(slots, "slots"));
    }

    public String getRunId() {
        return runId;
    }

    public Instant getRankedAt() {
        return rankedAt;
    }

    public String getTieBreakDescription() {
        return tieBreakDescription;
    }

    public List<RankedSlot> getSlots() {
        return slots;
    }
}
