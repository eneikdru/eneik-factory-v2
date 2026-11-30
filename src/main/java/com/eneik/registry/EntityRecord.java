package com.eneik.registry;

import java.util.Objects;

/**
 * Immutable registry record for a single coded entity.
 *
 * <p>Carries only coded identifiers and numeric weighting data. There is deliberately no field
 * for a personal or real name: the type itself makes such a leak unrepresentable.
 */
public final class EntityRecord {

    private final String entityId;
    private final String slotId;
    private final Tier tier;
    private final double baseWeight;
    private final double effectiveWeight;

    public EntityRecord(
            String entityId,
            String slotId,
            Tier tier,
            double baseWeight,
            double effectiveWeight) {
        this.entityId = Objects.requireNonNull(entityId, "entityId");
        this.slotId = Objects.requireNonNull(slotId, "slotId");
        this.tier = Objects.requireNonNull(tier, "tier");
        this.baseWeight = baseWeight;
        this.effectiveWeight = effectiveWeight;
    }

    public String entityId() {
        return entityId;
    }

    public String slotId() {
        return slotId;
    }

    public Tier tier() {
        return tier;
    }

    public double baseWeight() {
        return baseWeight;
    }

    public double effectiveWeight() {
        return effectiveWeight;
    }

    @Override
    public boolean equals(Object other) {
        if (this == other) {
            return true;
        }
        if (!(other instanceof EntityRecord)) {
            return false;
        }
        EntityRecord that = (EntityRecord) other;
        return Double.compare(baseWeight, that.baseWeight) == 0
                && Double.compare(effectiveWeight, that.effectiveWeight) == 0
                && entityId.equals(that.entityId)
                && slotId.equals(that.slotId)
                && tier == that.tier;
    }

    @Override
    public int hashCode() {
        return Objects.hash(entityId, slotId, tier, baseWeight, effectiveWeight);
    }

    @Override
    public String toString() {
        return "EntityRecord{entityId='" + entityId + "', slotId='" + slotId + "', tier=" + tier
                + ", baseWeight=" + baseWeight + ", effectiveWeight=" + effectiveWeight + '}';
    }
}
