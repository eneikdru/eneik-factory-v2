package com.eneik.ontology.registry;

import java.util.Objects;

/**
 * A single ontology entity, identified by code only.
 *
 * <p>Invariant: no real name is ever stored here. The record carries the
 * {@code ENT-xxx} code, the {@code SLOT-xx} binding and the weighting inputs
 * needed to derive an effective weight. Anything else is a leak.
 */
public final class OntologyEntity {

    private final String code;
    private final String slot;
    private final double baseWeight;
    private final double maxWeight;

    public OntologyEntity(String code, String slot, double baseWeight, double maxWeight) {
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
     * Effective weight for a given runtime multiplier.
     *
     * <p>{@code effective_weight = min(max_weight, base_weight * runtime_multiplier)}.
     * The hard ceiling is enforced here, not by the caller, so a T1 entity can
     * never exceed its ceiling regardless of the multiplier supplied.
     */
    public double effectiveWeight(double runtimeMultiplier) {
        if (runtimeMultiplier < 0.0d || Double.isNaN(runtimeMultiplier)) {
            throw new IllegalArgumentException("runtime_multiplier must be a non-negative number");
        }
        return Math.min(maxWeight, baseWeight * runtimeMultiplier);
    }

    @Override
    public boolean equals(Object other) {
        if (this == other) {
            return true;
        }
        if (!(other instanceof OntologyEntity)) {
            return false;
        }
        OntologyEntity that = (OntologyEntity) other;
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
        return "OntologyEntity[" + code + " -> " + slot + "]";
    }
}
