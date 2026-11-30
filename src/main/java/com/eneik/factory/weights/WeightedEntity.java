package com.eneik.factory.weights;

import java.util.Objects;

/**
 * A single entity together with its computed effective weight and owning tier.
 */
public final class WeightedEntity {

    private final String entityCode;
    private final Tier tier;
    private final double effectiveWeight;

    public WeightedEntity(String entityCode, Tier tier, double effectiveWeight) {
        this.entityCode = Objects.requireNonNull(entityCode, "entityCode");
        this.tier = Objects.requireNonNull(tier, "tier");
        this.effectiveWeight = effectiveWeight;
    }

    public String getEntityCode() {
        return entityCode;
    }

    public Tier getTier() {
        return tier;
    }

    public double getEffectiveWeight() {
        return effectiveWeight;
    }
}
