package com.eneik.registry;

import java.util.Objects;

/**
 * Result of resolving an entity code to its owning slot.
 *
 * <p>Contains only coded metadata. There is intentionally no real-name field: the backend layer
 * must not be able to reconstruct the underlying entity name from this value object.
 */
public final class CodeSlotResolution {

    private final String code;
    private final String slot;
    private final String tier;
    private final double effectiveWeight;

    public CodeSlotResolution(String code, String slot, String tier, double effectiveWeight) {
        this.code = Objects.requireNonNull(code, "code");
        this.slot = Objects.requireNonNull(slot, "slot");
        this.tier = Objects.requireNonNull(tier, "tier");
        this.effectiveWeight = effectiveWeight;
    }

    public String code() {
        return code;
    }

    public String slot() {
        return slot;
    }

    public String tier() {
        return tier;
    }

    public double effectiveWeight() {
        return effectiveWeight;
    }

    @Override
    public boolean equals(Object other) {
        if (this == other) {
            return true;
        }
        if (!(other instanceof CodeSlotResolution)) {
            return false;
        }
        CodeSlotResolution that = (CodeSlotResolution) other;
        return code.equals(that.code)
                && slot.equals(that.slot)
                && tier.equals(that.tier)
                && Double.compare(effectiveWeight, that.effectiveWeight) == 0;
    }

    @Override
    public int hashCode() {
        int result = code.hashCode();
        result = 31 * result + slot.hashCode();
        result = 31 * result + tier.hashCode();
        result = 31 * result + Double.hashCode(effectiveWeight);
        return result;
    }

    @Override
    public String toString() {
        return "CodeSlotResolution{code='" + code + "', slot='" + slot + "', tier='" + tier
                + "', effectiveWeight=" + effectiveWeight + '}';
    }
}
