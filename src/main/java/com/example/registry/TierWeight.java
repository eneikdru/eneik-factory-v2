package com.example.registry;

import java.math.BigDecimal;
import java.util.Objects;

/**
 * One row of the single tier table. The numeric values are data, not code:
 * this record only carries them, it never re-declares them.
 */
public record TierWeight(String tierCode, BigDecimal baseWeight, BigDecimal maxWeight) {

    public TierWeight {
        Objects.requireNonNull(tierCode, "tierCode");
        Objects.requireNonNull(baseWeight, "baseWeight");
        Objects.requireNonNull(maxWeight, "maxWeight");
        if (baseWeight.signum() <= 0 || maxWeight.signum() <= 0) {
            throw new WeightModelException("tier " + tierCode + " has a non-positive weight");
        }
        if (baseWeight.compareTo(maxWeight) > 0) {
            throw new WeightModelException("tier " + tierCode + " has base weight above its maximum");
        }
    }

    /** Effective weight is clamped by the tier's own maximum, never above it. */
    public BigDecimal effectiveWeight(BigDecimal runtimeMultiplier) {
        Objects.requireNonNull(runtimeMultiplier, "runtimeMultiplier");
        if (runtimeMultiplier.signum() < 0) {
            throw new WeightModelException("tier " + tierCode + " received a negative runtime multiplier");
        }
        BigDecimal scaled = baseWeight.multiply(runtimeMultiplier);
        return scaled.compareTo(maxWeight) > 0 ? maxWeight : scaled;
    }
}
