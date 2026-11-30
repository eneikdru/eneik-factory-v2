package com.eneik.factory.registry;

import java.util.Objects;

/**
 * Immutable registry record for a single coded entity.
 *
 * <p>The only referent is the rigid coded identifier {@code ENT-0NN}. There is deliberately no
 * personal or real-name field: the type system itself makes a name leak impossible.
 */
public final class CodedEntity {

    private final String code;
    private final String slot;
    private final Tier tier;
    private final double baseWeight;
    private final double effectiveWeight;

    public CodedEntity(String code, String slot, Tier tier, double baseWeight, double effectiveWeight) {
        this.code = Objects.requireNonNull(code, "code");
        this.slot = Objects.requireNonNull(slot, "slot");
        this.tier = Objects.requireNonNull(tier, "tier");
        this.baseWeight = baseWeight;
        this.effectiveWeight = effectiveWeight;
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
        return Double.compare(baseWeight, that.baseWeight) == 0
                && Double.compare(effectiveWeight, that.effectiveWeight) == 0
                && code.equals(that.code)
                && slot.equals(that.slot)
                && tier == that.tier;
    }

    @Override
    public int hashCode() {
        return Objects.hash(code, slot, tier, baseWeight, effectiveWeight);
    }

    @Override
    public String toString() {
        return "CodedEntity{code=" + code + ", slot=" + slot + ", tier=" + tier
                + ", baseWeight=" + baseWeight + ", effectiveWeight=" + effectiveWeight + '}';
    }
}
