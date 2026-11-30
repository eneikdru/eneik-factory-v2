package com.eneik.factory.weight;

import java.util.Objects;

/**
 * Result of resolving an entity's effective weight.
 *
 * <p>Carries both the resolved numeric value and the term that decided it, so a
 * caller can state whether the product or the cap produced the number.
 */
public final class EffectiveWeight {

    /** Which term of {@code min(max_weight, base_weight * runtime_multiplier)} decided the value. */
    public enum DecidedBy {
        PRODUCT,
        CAP
    }

    private final double value;
    private final DecidedBy decidedBy;

    public EffectiveWeight(double value, DecidedBy decidedBy) {
        this.value = value;
        this.decidedBy = Objects.requireNonNull(decidedBy, "decidedBy");
    }

    public double getValue() {
        return value;
    }

    public DecidedBy getDecidedBy() {
        return decidedBy;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) {
            return true;
        }
        if (!(o instanceof EffectiveWeight)) {
            return false;
        }
        EffectiveWeight other = (EffectiveWeight) o;
        return Double.compare(value, other.value) == 0 && decidedBy == other.decidedBy;
    }

    @Override
    public int hashCode() {
        return Objects.hash(value, decidedBy);
    }

    @Override
    public String toString() {
        return "EffectiveWeight{value=" + value + ", decidedBy=" + decidedBy + '}';
    }
}
