package com.eneik.registry;

/**
 * Weighting tier of a coded entity.
 *
 * <p>Each tier fixes its base weight and a hard ceiling. The ceiling is a rigid property of the
 * tier, not a per-record tunable, so a record can never be constructed above its tier ceiling.
 */
public enum Tier {

    /** Modern entities: base weight 5.0, ceiling 8.0. */
    T3(5.0, 8.0),

    /** Transitional layer: base weight 2.5, ceiling 4.0. */
    T2(2.5, 4.0),

    /** Classical floor: base weight 1.0, hard ceiling 1.5. */
    T1(1.0, 1.5);

    private final double baseWeight;
    private final double ceiling;

    Tier(double baseWeight, double ceiling) {
        this.baseWeight = baseWeight;
        this.ceiling = ceiling;
    }

    public double baseWeight() {
        return baseWeight;
    }

    public double ceiling() {
        return ceiling;
    }
}
