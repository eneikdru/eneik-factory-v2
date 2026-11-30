package com.eneik.factory.registry;

import java.util.Objects;

/**
 * Immutable, name-free view of a coded ontological entity.
 *
 * <p>Rigid designator: {@code entityId} is the only identity of this entity across the whole
 * system. There is deliberately no field carrying a personal or real name — the type itself
 * makes such a leak unrepresentable.
 */
public final class CodedEntity {

    private final String entityId;
    private final String slotId;
    private final int tier;
    private final double baseWeight;
    private final double weightCeiling;

    public CodedEntity(
            String entityId,
            String slotId,
            int tier,
            double baseWeight,
            double weightCeiling) {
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
        return "CodedEntity{"
                + "entityId='" + entityId + '\''
                + ", slotId='" + slotId + '\''
                + ", tier=" + tier
                + ", baseWeight=" + baseWeight
                + ", weightCeiling=" + weightCeiling
                + '}';
    }
}
