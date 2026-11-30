package com.eneik.factory.weights;

import java.util.Objects;

/**
 * A single entity as seen by the weight read model.
 *
 * <p>Only the fields the read model needs are carried here; the read model must
 * not depend on the full entity aggregate.</p>
 */
public final class WeightedEntity {

    private final String entityId;
    private final Tier tier;
    private final double effectiveWeight;

    public WeightedEntity(String entityId, Tier tier, double effectiveWeight) {
        this.entityId = Objects.requireNonNull(entityId, "entityId");
        this.tier = Objects.requireNonNull(tier, "tier");
        if (Double.isNaN(effectiveWeight) || Double.isInfinite(effectiveWeight)) {
            throw new IllegalArgumentException("effectiveWeight must be finite: " + effectiveWeight);
        }
        if (effectiveWeight < 0.0d) {
            throw new IllegalArgumentException("effectiveWeight must be non-negative: " + effectiveWeight);
        }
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

    @Override
    public boolean equals(Object other) {
        if (this == other) {
            return true;
        }
        if (!(other instanceof WeightedEntity)) {
            return false;
        }
        WeightedEntity that = (WeightedEntity) other;
        return entityId.equals(that.entityId)
                && tier == that.tier
                && Double.compare(effectiveWeight, that.effectiveWeight) == 0;
    }

    @Override
    public int hashCode() {
        return Objects.hash(entityId, tier, effectiveWeight);
    }

    @Override
    public String toString() {
        return "WeightedEntity{entityId='" + entityId + "', tier=" + tier
                + ", effectiveWeight=" + effectiveWeight + '}';
    }
}
