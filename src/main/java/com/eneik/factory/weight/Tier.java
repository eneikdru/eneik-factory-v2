package com.eneik.factory.weight;

/**
 * Weight tier with a rigid base weight and a hard ceiling.
 *
 * <p>The ceiling is a necessary property of the tier: no code path may produce an
 * effective weight above {@link #ceiling()} for an entity of this tier.
 */
public enum Tier {
    /** Modern entities: decisive priority. */
    T3(5.0d, 8.0d),
    /** Transitional layer. */
    T2(2.5d, 4.0d),
    /** Classical base floor: hard ceiling. */
    T1(1.0d, 1.5d);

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
