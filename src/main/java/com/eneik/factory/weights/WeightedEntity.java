package com.eneik.factory.weights;

import java.util.Objects;

/**
 * A stored entity together with its computed effective weight and tier.
 */
public final class WeightedEntity {

    private final String entityId;
    private final Tier tier;
    private final double effectiveWeight;

    public WeightedEntity(String entityId, Tier tier, double effectiveWeight) {
        this.entityId = Objects.requireNonNull(entityId, "entityId");
        this.tier = Objects.requireNonNull(tier, "tier");
        this.effectiveWeight = effectiveWeight;
    }

    public String entityId() {
        return entityId;
    }

    public Tier tier() {
        return tier;
    }

    public double effectiveWeight() {
        return effectiveWeight;
    }
}
