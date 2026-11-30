package com.example.registry;

import java.math.BigDecimal;
import java.util.Objects;

/** A registered entity carrying its tier, base weight and maximum weight. */
public record EntityWeight(String entityCode, String tierCode, BigDecimal baseWeight, BigDecimal maxWeight) {

    public EntityWeight {
        Objects.requireNonNull(entityCode, "entityCode");
        Objects.requireNonNull(tierCode, "tierCode");
        Objects.requireNonNull(baseWeight, "baseWeight");
        Objects.requireNonNull(maxWeight, "maxWeight");
    }

    public BigDecimal effectiveWeight(BigDecimal runtimeMultiplier) {
        Objects.requireNonNull(runtimeMultiplier, "runtimeMultiplier");
        if (runtimeMultiplier.signum() < 0) {
            throw new WeightModelException("entity " + entityCode + " received a negative runtime multiplier");
        }
        BigDecimal scaled = baseWeight.multiply(runtimeMultiplier);
        return scaled.compareTo(maxWeight) > 0 ? maxWeight : scaled;
    }
}
