package com.example.registry;

import java.math.BigDecimal;
import java.util.Objects;

/**
 * A weight tier as stored in the {@code weight_tier} table.
 *
 * <p>The numeric base/max values are never hard-coded here: they are read from the
 * single tier table at startup. This type only carries the values it was given.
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
     *
     * @param runtimeMultiplier non-negative multiplier applied to the base weight
     * @return {@code min(maxWeight, baseWeight * runtimeMultiplier)}
     */
    public BigDecimal effectiveWeight(BigDecimal runtimeMultiplier) {
        Objects.requireNonNull(runtimeMultiplier, "runtimeMultiplier");
        if (runtimeMultiplier.signum() < 0) {
            throw new IllegalArgumentException("runtimeMultiplier must not be negative");
        }
        BigDecimal scaled = baseWeight.multiply(runtimeMultiplier);
        return scaled.compareTo(maxWeight) > 0 ? maxWeight : scaled;
    }

    @Override
    public String toString() {
        return "WeightTier{" + tierCode + ", base=" + baseWeight + ", max=" + maxWeight + '}';
    }
}
