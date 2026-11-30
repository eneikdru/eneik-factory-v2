package com.eneik.factory.retrieval;

/**
 * One stored retrieval selection: a slot id, its tier, base and effective
 * weights, the tie-break that was applied, its rank position within the run,
 * and (for failed slots) the failure reason.
 */
public record RetrievalSelection(
        String slotId,
        String tier,
        double baseWeight,
        double effectiveWeight,
        String tieBreak,
        int rankPosition,
        boolean selected,
        String failureReason) {

    public RetrievalSelection {
        if (slotId == null || slotId.isBlank()) {
            throw new IllegalArgumentException("slotId must not be blank");
        }
        if (tier == null || tier.isBlank()) {
            throw new IllegalArgumentException("tier must not be blank");
        }
        if (tieBreak == null || tieBreak.isBlank()) {
            throw new IllegalArgumentException("tieBreak must not be blank");
        }
        if (rankPosition < 1) {
            throw new IllegalArgumentException("rankPosition must be >= 1");
        }
    }

    public static RetrievalSelection selected(String slotId,
                                              String tier,
                                              double baseWeight,
                                              double effectiveWeight,
                                              String tieBreak,
                                              int rankPosition) {
        return new RetrievalSelection(
                slotId, tier, baseWeight, effectiveWeight, tieBreak, rankPosition, true, null);
    }

    public static RetrievalSelection failed(String slotId, String failureReason) {
        return new RetrievalSelection(
                slotId, "T1", 1.0d, 1.0d, "FAILED_SLOT", 1, false, failureReason);
    }
}
