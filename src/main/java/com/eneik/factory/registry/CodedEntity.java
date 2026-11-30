package com.eneik.factory.registry;

import java.util.Objects;

/**
 * Immutable registry record for a single coded entity.
 *
 * <p>The coded id (ENT-001..ENT-086) is the rigid designator: it is the only
 * identifier exposed by this type. No personal or real-name field exists here
 * by construction, so downstream weighting and ranking code has no path to a
 * real name.</p>
 */
public final class CodedEntity {

    private final String entityId;
    private final String slotId;
    private final Tier tier;
    private final double baseWeight;
    private final double weightCeiling;

    public CodedEntity(String entityId, String slotId, Tier tier, double baseWeight, double weightCeiling) {
        this.entityId = Objects.requireNonNull(entityId, "entityId");
        this.slotId = Objects.requireNonNull(slotId, "slotId");
        this.tier = Objects.requireNonNull(tier, "tier");
        this.baseWeight = baseWeight;
        this.weightCeiling = weightCeiling;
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

    public double weightCeiling() {
        return weightCeiling;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) {
            return true;
        }
        if (!(o instanceof CodedEntity)) {
            return false;
        }
        CodedEntity other = (CodedEntity) o;
        return entityId.equals(other.entityId)
                && slotId.equals(other.slotId)
                && tier == other.tier
                && Double.compare(baseWeight, other.baseWeight) == 0
                && Double.compare(weightCeiling, other.weightCeiling) == 0;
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
