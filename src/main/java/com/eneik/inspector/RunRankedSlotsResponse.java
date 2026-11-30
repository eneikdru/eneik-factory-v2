package com.eneik.inspector;

import java.util.List;
import java.util.Objects;

/**
 * Response body for {@code GET /api/inspector/runs/{runId}/ranked-slots}.
 *
 * <p>Field names are rigid and match {@code RunRankedSlotsResponse} in the
 * OpenAPI contract.</p>
 */
public final class RunRankedSlotsResponse {

    private final String runId;
    private final String tieBreakDescription;
    private final List<RankedSlotView> slots;

    public RunRankedSlotsResponse(String runId, String tieBreakDescription, List<RankedSlotView> slots) {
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

    public List<RankedSlotView> getSlots() {
        return slots;
    }
}
