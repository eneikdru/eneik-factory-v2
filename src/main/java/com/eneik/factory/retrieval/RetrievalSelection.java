package com.eneik.factory.retrieval;

import java.math.BigDecimal;
import java.util.Objects;

/**
 * One stored retrieval decision: which slot was selected, at what effective
 * weight, and which tie-break rule decided it.
 *
 * <p>Weight is a {@link BigDecimal} so the value that crosses the JSON boundary
 * and the value stored in {@code DECIMAL(6,3)} are the same numeric type; tests
 * compare with {@code compareTo}, never with raw ordering on a parsed double.
 */
public record RetrievalSelection(String slotId, BigDecimal effectiveWeight, String tieBreak) {

    public RetrievalSelection {
        Objects.requireNonNull(slotId, "slotId");
        Objects.requireNonNull(effectiveWeight, "effectiveWeight");
        Objects.requireNonNull(tieBreak, "tieBreak");
        if (slotId.isBlank()) {
            throw new IllegalArgumentException("slotId must not be blank");
        }
        if (effectiveWeight.signum() < 0) {
            throw new IllegalArgumentException("effectiveWeight must be non-negative");
        }
    }
}
