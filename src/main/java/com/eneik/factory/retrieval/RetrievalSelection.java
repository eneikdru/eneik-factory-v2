package com.eneik.factory.retrieval;

import java.math.BigDecimal;
import java.util.Objects;

/**
 * One persisted retrieval decision: which slot was selected, with what effective
 * weight, and which tie-break rule resolved the ordering.
 */
public record RetrievalSelection(
        String slotId,
        String entityId,
        BigDecimal effectiveWeight,
        String tieBreak) {

    public RetrievalSelection {
        Objects.requireNonNull(slotId, "slotId");
        Objects.requireNonNull(effectiveWeight, "effectiveWeight");
        Objects.requireNonNull(tieBreak, "tieBreak");
    }
}
