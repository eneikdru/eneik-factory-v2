package com.eneik.registry;

import java.util.Objects;

/**
 * Immutable coded-entity record resolved by the registry.
 *
 * <p>Rigid designator: the only identity of a record is its coded id
 * ({@code ENT-001..ENT-086}). There is deliberately no personal or real-name
 * field on this type, so no downstream weighting or ranking code can obtain a
 * real name from a resolved record.</p>
 */
public final class EntityRecord {

    private final String codedId;
    private final String slot;
    private final Tier tier;
    private final double baseWeight;
    private final double effectiveWeight;

    public EntityRecord(String codedId, String slot, Tier tier, double baseWeight, double effectiveWeight) {
        this.codedId = Objects.requireNonNull(codedId, "codedId");
        this.slot = Objects.requireNonNull(slot, "slot");
        this.tier = Objects.requireNonNull(tier, "tier");
        this.baseWeight = baseWeight;
        this.effectiveWeight = effectiveWeight;
    }

    public String codedId() {
        return codedId;
    }

    public String slot() {
        return slot;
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
                && codedId.equals(that.codedId)
                && slot.equals(that.slot)
                && tier == that.tier;
    }

    @Override
    public int hashCode() {
        return Objects.hash(codedId, slot, tier, baseWeight, effectiveWeight);
    }

    @Override
    public String toString() {
        return "EntityRecord{codedId=" + codedId
                + ", slot=" + slot
                + ", tier=" + tier
                + ", baseWeight=" + baseWeight
                + ", effectiveWeight=" + effectiveWeight
                + '}';
    }
}
