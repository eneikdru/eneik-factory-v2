package com.eneik.production.registry;

import java.math.BigDecimal;
import java.util.Objects;

/**
 * One row of the single tier table. Immutable value object.
 */
public final class EntityWeightTier {

    private final String tierCode;
    private final BigDecimal baseWeight;
    private final BigDecimal maxWeight;

    public EntityWeightTier(String tierCode, BigDecimal baseWeight, BigDecimal maxWeight) {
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
}
