package com.eneik.factory.weight;

/**
 * Weight tiers with their base weights and hard ceilings.
 *
 * <p>Rigid designation: each constant fixes one meaning for the whole system.
 * T3 (modern) outranks T2 (transitional) which outranks T1 (classical floor).
 */
public enum Tier {

    /** Modern entities: base 5.0, ceiling 8.0. */
    T3(5.0d, 8.0d),

    /** Transitional entities: base 2.5, ceiling 4.0. */
    T2(2.5d, 4.0d),

    /** Classical floor: base 1.0, hard ceiling 1.5. */
    T1(1.0d, 1.5d);

    private final double baseWeight;
    private final double ceiling;

    Tier(double baseWeight, double ceiling) {
        this.baseWeight = baseWeight;
        this.ceiling = ceiling;
    }

    /** @return the tier base weight */
    public double baseWeight() {
        return baseWeight;
    }

    /** @return the hard ceiling no effective weight may exceed for this tier */
    public double ceiling() {
        return ceiling;
    }
}
