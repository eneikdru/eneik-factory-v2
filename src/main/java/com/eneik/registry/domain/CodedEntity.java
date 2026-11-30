package com.eneik.registry.domain;

import java.util.Objects;

/**
 * Immutable registry record for a single coded entity.
 *
 * <p>Deliberately carries no personal or real-name field: the only identity of
 * an entity is its coded id (ENT-001..ENT-086). This is the structural guarantee
 * that downstream weighting and ranking code has no path to a real name.
 */
public final class CodedEntity {

    private final String entityId;
    private final String slotId;
    private final Tier tier;
    private final double baseWeight;
    private final double ceilingWeight;

    public CodedEntity(String entityId, String slotId, Tier tier) {
        this.entityId = Objects.requireNonNull(entityId, "entityId");
        this.slotId = Objects.requireNonNull(slotId, "slotId");
        this.tier = Objects.requireNonNull(tier, "tier");
        this.baseWeight = tier.baseWeight();
        this.ceilingWeight = tier.ceilingWeight();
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

    public double ceilingWeight() {
        return ceilingWeight;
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
        return entityId.equals(that.entityId)
                && slotId.equals(that.slotId)
                && tier == that.tier;
    }

    @Override
    public int hashCode() {
        return Objects.hash(entityId, slotId, tier);
    }

    @Override
    public String toString() {
        return "CodedEntity{" + entityId + ", " + slotId + ", " + tier + "}";
    }
}
