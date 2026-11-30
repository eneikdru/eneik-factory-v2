package com.example.registry;

import java.math.BigDecimal;
import java.util.Objects;

/**
 * A single tier row from the weight_tier table. The numeric base/max weights
 * are stored in the database and loaded here; they are not duplicated in code.
 */
public final class WeightTier {

    private final String tierCode;
    private final BigDecimal baseWeight;
    private final BigDecimal maxWeight;

    public WeightTier(String tierCode, BigDecimal baseWeight, BigDecimal maxWeight) {
        this.tierCode = Objects.requireNonNull(tierCode, "tierCode");
        this.baseWeight = Objects.requireNonNull(baseWeight, "baseWeight");
        this.maxWeight = Objects.requireNonNull(maxWeight, "maxWeight");
    }

    public String tierCode() {
        return tierCode;
    }

    public BigDecimal baseWeight() {
        return baseWeight;
    }

    public BigDecimal maxWeight() {
        return maxWeight;
    }

    /**
     * Effective weight for a runtime multiplier, clamped to the tier ceiling.
     * T1 can never exceed its max (1.5) under any multiplier.
     */
    public BigDecimal effectiveWeight(BigDecimal runtimeMultiplier) {
        Objects.requireNonNull(runtimeMultiplier, "runtimeMultiplier");
        if (runtimeMultiplier.signum() < 0) {
            throw new IllegalArgumentException("runtimeMultiplier must be non-negative");
        }
        BigDecimal scaled = baseWeight.multiply(runtimeMultiplier);
        return scaled.compareTo(maxWeight) > 0 ? maxWeight : scaled;
    }
}
