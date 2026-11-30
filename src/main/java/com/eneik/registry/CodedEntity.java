package com.eneik.registry;

import java.util.Objects;

/**
 * Immutable registry record for a single coded entity.
 *
 * <p>By construction this type carries no personal or real-name field: the only
 * identity it exposes is the rigid coded identifier {@code ENT-0NN}. Downstream
 * weighting and ranking code therefore has no path to a real name.
 */
public final class CodedEntity {

    private final String code;
    private final String slot;
    private final Tier tier;
    private final double baseWeight;
    private final double weightCeiling;

    public CodedEntity(String code, String slot, Tier tier, double baseWeight, double weightCeiling) {
        this.code = Objects.requireNonNull(code, "code");
        this.slot = Objects.requireNonNull(slot, "slot");
        this.tier = Objects.requireNonNull(tier, "tier");
        this.baseWeight = baseWeight;
        this.weightCeiling = weightCeiling;
    }

    public String code() {
        return code;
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
        return Double.compare(baseWeight, that.baseWeight) == 0
                && Double.compare(weightCeiling, that.weightCeiling) == 0
                && code.equals(that.code)
                && slot.equals(that.slot)
                && tier == that.tier;
    }

    @Override
    public int hashCode() {
        return Objects.hash(code, slot, tier, baseWeight, weightCeiling);
    }

    @Override
    public String toString() {
        return "CodedEntity[code=" + code + ", slot=" + slot + ", tier=" + tier
                + ", baseWeight=" + baseWeight + ", weightCeiling=" + weightCeiling + "]";
    }
}
