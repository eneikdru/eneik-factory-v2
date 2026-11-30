package com.eneik.registry;

import java.math.BigDecimal;
import java.util.Objects;

/**
 * A single tier row loaded from the weight_tier table.
 * The numeric constants live ONLY in the database migration; this type merely
 * carries whatever the single source of truth says.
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

    @Override
    public String toString() {
        return "WeightTier{" + tierCode + ", base=" + baseWeight + ", max=" + maxWeight + '}';
    }
}
