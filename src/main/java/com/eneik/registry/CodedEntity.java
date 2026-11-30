package com.eneik.registry;

import java.util.Objects;

/**
 * Immutable resolved view of a coded entity.
 *
 * <p>By construction this type carries no personal or real-name field: the only
 * identity it exposes is the rigid coded identifier {@code ENT-xxx}. Downstream
 * weighting and ranking code therefore has no path to a real name.
 */
public final class CodedEntity {

    private final String entityId;
    private final String slotId;
    private final int tier;
    private final double baseWeight;
    private final double weightCeiling;

    public CodedEntity(String entityId, String slotId, int tier, double baseWeight, double weightCeiling) {
        this.entityId = Objects.requireNonNull(entityId, "entityId");
        this.slotId = Objects.requireNonNull(slotId, "slotId");
        this.tier = tier;
        this.baseWeight = baseWeight;
        this.weightCeiling = weightCeiling;
    }

    public String entityId() {
        return entityId;
    }

    public String slotId() {
        return slotId;
    }

    public int tier() {
        return tier;
    }

    public double baseWeight() {
        return baseWeight;
    }

    public double weightCeiling() {
        return weightCeiling;
    }

    @Override
    public boolean equals(Object other) {
        if (this == other) {
            return true;
        }
        if (!(other instanceof CodedEntity)) {
            return false;
        }
        CodedEntity that = (CodedEntity) other;
        return tier == that.tier
                && Double.compare(baseWeight, that.baseWeight) == 0
                && Double.compare(weightCeiling, that.weightCeiling) == 0
                && entityId.equals(that.entityId)
                && slotId.equals(that.slotId);
    }

    @Override
    public int hashCode() {
        return Objects.hash(entityId, slotId, tier, baseWeight, weightCeiling);
    }

    @Override
    public String toString() {
        return "CodedEntity{" + entityId + ", slot=" + slotId + ", tier=" + tier
                + ", baseWeight=" + baseWeight + ", weightCeiling=" + weightCeiling + '}';
    }
}
