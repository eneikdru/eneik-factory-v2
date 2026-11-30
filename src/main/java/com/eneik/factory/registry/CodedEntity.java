package com.eneik.factory.registry;

import java.util.Objects;

/**
 * A coded ontology entity. Carries only coded identifiers, a slot, a tier and
 * weights; it deliberately has no real or personal name field.
 */
public final class CodedEntity {

    private final String codedId;
    private final String slot;
    private final Tier tier;
    private final double baseWeight;
    private final double effectiveWeight;

    public CodedEntity(String codedId, String slot, Tier tier, double baseWeight, double effectiveWeight) {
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
        if (!(other instanceof CodedEntity)) {
            return false;
        }
        CodedEntity that = (CodedEntity) other;
        return Double.compare(that.baseWeight, baseWeight) == 0
                && Double.compare(that.effectiveWeight, effectiveWeight) == 0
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
        return "CodedEntity{" + codedId + ", slot=" + slot + ", tier=" + tier
                + ", baseWeight=" + baseWeight + ", effectiveWeight=" + effectiveWeight + '}';
    }
}
