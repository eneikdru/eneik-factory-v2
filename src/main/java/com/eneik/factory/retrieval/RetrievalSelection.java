package com.eneik.factory.retrieval;

import java.math.BigDecimal;
import java.util.Objects;

/**
 * One selected slot in a retrieval run, with the effective weight that justified it.
 *
 * <p>The weight is a {@link BigDecimal} on purpose: it crosses a JSON boundary in the
 * API layer, and JSON has no canonical numeric type, so the audit trail keeps the exact
 * decimal value rather than a binary float that could compare unequal after a round trip.
 */
public record RetrievalSelection(String slotId, String entityId, BigDecimal effectiveWeight) {

    public RetrievalSelection {
        Objects.requireNonNull(slotId, "slotId");
        Objects.requireNonNull(entityId, "entityId");
        Objects.requireNonNull(effectiveWeight, "effectiveWeight");
        if (effectiveWeight.signum() < 0) {
            throw new IllegalArgumentException("effectiveWeight must not be negative: " + effectiveWeight);
        }
    }
}
