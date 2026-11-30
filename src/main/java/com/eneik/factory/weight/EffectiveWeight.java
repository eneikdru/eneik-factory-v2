package com.eneik.factory.weight;

/**
 * Immutable result of resolving an effective weight.
 *
 * <p>{@code decidedBy} states which term of min(max_weight, base_weight * runtime_multiplier)
 * produced {@code value}: the product or the cap.
 */
public final class EffectiveWeight {

    public enum DecidedBy {
        PRODUCT,
        CAP
    }

    private final double value;
    private final DecidedBy decidedBy;
    private final double baseWeight;
    private final double runtimeMultiplier;
    private final double maxWeight;

    public EffectiveWeight(double value,
                           DecidedBy decidedBy,
                           double baseWeight,
                           double runtimeMultiplier,
                           double maxWeight) {
        this.value = value;
        this.decidedBy = decidedBy;
        this.baseWeight = baseWeight;
        this.runtimeMultiplier = runtimeMultiplier;
        this.maxWeight = maxWeight;
    }

    public double value() {
        return value;
    }

    public DecidedBy decidedBy() {
        return decidedBy;
    }

    public double baseWeight() {
        return baseWeight;
    }

    public double runtimeMultiplier() {
        return runtimeMultiplier;
    }

    public double maxWeight() {
        return maxWeight;
    }
}
