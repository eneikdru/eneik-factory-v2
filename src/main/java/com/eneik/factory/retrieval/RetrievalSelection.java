package com.eneik.factory.retrieval;

/**
 * One stored retrieval selection: a slot id, its effective weight, whether it
 * was selected, and (for failed slots) the failure reason.
 */
public record RetrievalSelection(
        String slotId,
        double effectiveWeight,
        boolean selected,
        String failureReason) {

    public RetrievalSelection {
        if (slotId == null || slotId.isBlank()) {
            throw new IllegalArgumentException("slotId must not be blank");
        }
    }

    public static RetrievalSelection selected(String slotId, double effectiveWeight) {
        return new RetrievalSelection(slotId, effectiveWeight, true, null);
    }

    public static RetrievalSelection failed(String slotId, String failureReason) {
        return new RetrievalSelection(slotId, 0.0d, false, failureReason);
    }
}
