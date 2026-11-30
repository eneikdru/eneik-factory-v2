package com.eneik.factory.retrieval;

import java.math.BigDecimal;
import java.util.Objects;

/**
 * One selected slot within a retrieval run, carrying the weights that produced
 * the selection and the tie-break that resolved ordering.
 */
public record RetrievalSelection(
        String slotId,
        String entityId,
        String tier,
        BigDecimal baseWeight,
        BigDecimal effectiveWeight,
        String tieBreak) {

    public RetrievalSelection {
        Objects.requireNonNull(slotId, "slotId");
        Objects.requireNonNull(entityId, "entityId");
        Objects.requireNonNull(tier, "tier");
        Objects.requireNonNull(baseWeight, "baseWeight");
        Objects.requireNonNull(effectiveWeight, "effectiveWeight");
        Objects.requireNonNull(tieBreak, "tieBreak");
        if (baseWeight.signum() < 0 || effectiveWeight.signum() < 0) {
            throw new IllegalArgumentException("Weights must be non-negative");
        }
    }
}
