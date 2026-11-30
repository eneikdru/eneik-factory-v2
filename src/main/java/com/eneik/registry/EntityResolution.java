package com.eneik.registry;

import java.util.Objects;

/**
 * Coded resolution of a single entity code.
 *
 * <p>Contains the owning slot and the coded metadata only. There is deliberately no field for a
 * real name: the response shape makes such a leak unrepresentable.
 */
public final class EntityResolution {

    private final String code;
    private final String slot;
    private final Tier tier;
    private final double baseWeight;
    private final double effectiveWeight;

    public EntityResolution(
            String code,
            String slot,
            Tier tier,
            double baseWeight,
            double effectiveWeight) {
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
        if (!(other instanceof EntityResolution)) {
            return false;
        }
        EntityResolution that = (EntityResolution) other;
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
        return "EntityResolution{code='" + code + "', slot='" + slot + "', tier=" + tier
                + ", baseWeight=" + baseWeight + ", effectiveWeight=" + effectiveWeight + '}';
    }
}
