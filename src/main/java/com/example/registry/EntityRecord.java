package com.example.registry;

import java.util.Objects;

/**
 * One ontology entity, identified by code only.
 *
 * <p>There is intentionally no field for a human-readable name: the registry
 * works on codes alone, so a real name can never be persisted downstream.
 */
public final class EntityRecord {

    private final String code;
    private final String slot;
    private final double baseWeight;
    private final double maxWeight;

    public EntityRecord(String code, String slot, double baseWeight, double maxWeight) {
        this.code = Objects.requireNonNull(code, "code");
        this.slot = Objects.requireNonNull(slot, "slot");
        this.baseWeight = baseWeight;
        this.maxWeight = maxWeight;
    }

    public String code() {
        return code;
    }

    public String slot() {
        return slot;
    }

    public double baseWeight() {
        return baseWeight;
    }

    public double maxWeight() {
        return maxWeight;
    }

    /**
     * Effective weight under a runtime multiplier, clamped by the tier ceiling.
     *
     * <p>effective_weight = min(max_weight, base_weight * runtime_multiplier)
     */
    public double effectiveWeight(double runtimeMultiplier) {
        return Math.min(maxWeight, baseWeight * runtimeMultiplier);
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
        return code.equals(that.code)
                && slot.equals(that.slot)
                && Double.compare(baseWeight, that.baseWeight) == 0
                && Double.compare(maxWeight, that.maxWeight) == 0;
    }

    @Override
    public int hashCode() {
        return Objects.hash(code, slot, baseWeight, maxWeight);
    }

    @Override
    public String toString() {
        return "EntityRecord{code=" + code + ", slot=" + slot + "}";
    }
}
