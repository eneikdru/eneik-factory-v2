package com.eneik.factory.retrieval;

/**
 * One stored retrieval selection: a slot id, its tier, its base and effective
 * weights, whether it was selected, and (for failed slots) the failure reason.
 *
 * <p>Weights are carried as {@code double} for arithmetic convenience but are
 * persisted as {@code DECIMAL(6,3)}; callers comparing persisted values must
 * use an explicit tolerance comparison rather than raw equality.
 */
public record RetrievalSelection(
        String slotId,
        String tier,
        double baseWeight,
        double effectiveWeight,
        boolean selected,
        String failureReason) {

    public RetrievalSelection {
        if (slotId == null || slotId.isBlank()) {
            throw new IllegalArgumentException("slotId must not be blank");
        }
        if (tier == null || !(tier.equals("T1") || tier.equals("T2") || tier.equals("T3"))) {
            throw new IllegalArgumentException("tier must be one of T1, T2, T3");
        }
        if (baseWeight <= 0.0d) {
            throw new IllegalArgumentException("baseWeight must be positive");
        }
        if (effectiveWeight < 0.0d) {
            throw new IllegalArgumentException("effectiveWeight must not be negative");
        }
        if (selected && failureReason != null) {
            throw new IllegalArgumentException("a selected slot must not carry a failure reason");
        }
        if (!selected && failureReason == null) {
            throw new IllegalArgumentException("a failed slot must carry a failure reason");
        }
    }

    public static RetrievalSelection selected(String slotId,
                                              String tier,
                                              double baseWeight,
                                              double effectiveWeight) {
        return new RetrievalSelection(slotId, tier, baseWeight, effectiveWeight, true, null);
    }

    public static RetrievalSelection failed(String slotId,
                                            String tier,
                                            double baseWeight,
                                            String failureReason) {
        return new RetrievalSelection(slotId, tier, baseWeight, 0.0d, false, failureReason);
    }
}
