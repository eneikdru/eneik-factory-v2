package com.eneik.factory.weight;

/**
 * Weight tier of an entity.
 *
 * <p>Each tier carries a hard ceiling. The ceiling is a property of the tier itself, not of the
 * caller, so that no code path can compute an effective weight above the tier ceiling.
 */
public enum Tier {

    /** Base classical floor: base weight 1.0, hard ceiling 1.5. */
    T1(1.0d, 1.5d),

    /** Transitional layer: base weight 2.5, ceiling 4.0. */
    T2(2.5d, 4.0d),

    /** Modern entities: base weight 5.0, ceiling 8.0. */
    T3(5.0d, 8.0d);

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
