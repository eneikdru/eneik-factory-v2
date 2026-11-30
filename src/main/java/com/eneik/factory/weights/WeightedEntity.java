package com.eneik.factory.weights;

import java.util.Objects;

/**
 * A single entity as exposed by the effective-weight read model.
 *
 * <p>Immutable value object. {@code effectiveWeight} is the computed weight after tier
 * calibration; it is the sort key of the read model.
 */
public final class WeightedEntity {

    private final String entityCode;
    private final Tier tier;
    private final double effectiveWeight;

    public WeightedEntity(String entityCode, Tier tier, double effectiveWeight) {
        this.entityCode = Objects.requireNonNull(entityCode, "entityCode");
        this.tier = Objects.requireNonNull(tier, "tier");
        if (Double.isNaN(effectiveWeight) || Double.isInfinite(effectiveWeight)) {
            throw new IllegalArgumentException("effectiveWeight must be finite: " + effectiveWeight);
        }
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

    @Override
    public boolean equals(Object other) {
        if (this == other) {
            return true;
        }
        if (!(other instanceof WeightedEntity)) {
            return false;
        }
        WeightedEntity that = (WeightedEntity) other;
        return Double.compare(that.effectiveWeight, effectiveWeight) == 0
                && entityCode.equals(that.entityCode)
                && tier == that.tier;
    }

    @Override
    public int hashCode() {
        return Objects.hash(entityCode, tier, effectiveWeight);
    }

    @Override
    public String toString() {
        return "WeightedEntity{" + entityCode + ", tier=" + tier + ", effectiveWeight=" + effectiveWeight + '}';
    }
}
