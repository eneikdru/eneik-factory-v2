package com.eneik.factory.retrieval;

import java.math.BigDecimal;
import java.util.Objects;

/** One stored retrieval decision: which slot was selected, at what weight, and why. */
public record RetrievalSelection(
        String slotId,
        String entityId,
        BigDecimal effectiveWeight,
        String tier,
        String tieBreak,
        int rankPosition,
        boolean failed) {

    public RetrievalSelection {
        Objects.requireNonNull(slotId, "slotId");
        Objects.requireNonNull(entityId, "entityId");
        Objects.requireNonNull(effectiveWeight, "effectiveWeight");
        Objects.requireNonNull(tier, "tier");
        Objects.requireNonNull(tieBreak, "tieBreak");
        if (effectiveWeight.signum() < 0) {
            throw new IllegalArgumentException("effectiveWeight must not be negative");
        }
        if (rankPosition < 0) {
            throw new IllegalArgumentException("rankPosition must not be negative");
        }
    }
}
