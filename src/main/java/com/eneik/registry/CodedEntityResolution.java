package com.eneik.registry;

import java.util.Objects;

/**
 * Immutable resolution of a single coded entity: its coded id, slot, tier and
 * weights.
 *
 * <p>There is intentionally no field or accessor for a personal or real name.
 * The coded id is the only referent exposed by this type.</p>
 */
public final class CodedEntityResolution {

    private final String codedId;
    private final String slot;
    private final Tier tier;
    private final double baseWeight;
    private final double effectiveWeight;

    public CodedEntityResolution(
            String codedId,
            String slot,
            Tier tier,
            double baseWeight,
            double effectiveWeight) {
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
        if (!(other instanceof CodedEntityResolution)) {
            return false;
        }
        CodedEntityResolution that = (CodedEntityResolution) other;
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
        return "CodedEntityResolution{"
                + "codedId='" + codedId + '\''
                + ", slot='" + slot + '\''
                + ", tier=" + tier
                + ", baseWeight=" + baseWeight
                + ", effectiveWeight=" + effectiveWeight
                + '}';
    }
}
