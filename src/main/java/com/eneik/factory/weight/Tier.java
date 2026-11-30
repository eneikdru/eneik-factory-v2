package com.eneik.factory.weight;

/**
 * Weight tier of an entity.
 *
 * <p>Each tier is a rigid designator: its base weight and its hard ceiling are
 * fixed for the lifetime of the system and are never derived from external
 * input. The ceiling is the absolute upper bound of any effective weight
 * computed for an entity of this tier, regardless of multiplier.
 */
public enum Tier {

    /** Base classical floor: base 1.0, hard ceiling 1.5. */
    T1(1.0d, 1.5d),

    /** Transitional layer: base 2.5, ceiling 4.0. */
    T2(2.5d, 4.0d),

    /** Modern entities: base 5.0, ceiling 8.0. */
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
