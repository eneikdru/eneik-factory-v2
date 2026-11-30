package com.eneik.factory.weight;

/**
 * Weight tier with its rigid base weight.
 *
 * <p>Each constant fixes the base weight for that tier. The base weight is part
 * of the tier's identity and must not be redefined elsewhere.
 */
public enum Tier {

    /** Modern entities: base 5.0, ceiling 8.0. */
    T3(5.0d),

    /** Transitional layer: base 2.5, ceiling 4.0. */
    T2(2.5d),

    /** Classical floor: base 1.0, hard ceiling 1.5. */
    T1(1.0d);

    private final double baseWeight;

    Tier(double baseWeight) {
        this.baseWeight = baseWeight;
    }

    /**
     * Returns the fixed base weight for this tier.
     *
     * @return the base weight
     */
    public double baseWeight() {
        return baseWeight;
    }
}
