package com.eneik.registry.domain;

/**
 * Weight tier of a coded entity.
 *
 * <p>T3 (modern) dominates T2 (transitional) which dominates T1 (classical floor).
 * The tier is a rigid designator: the enum constant name is the only meaning it
 * carries anywhere in the system.
 */
public enum Tier {
    T1(1.0d, 1.5d),
    T2(2.5d, 4.0d),
    T3(5.0d, 8.0d);

    private final double baseWeight;
    private final double ceilingWeight;

    Tier(double baseWeight, double ceilingWeight) {
        this.baseWeight = baseWeight;
        this.ceilingWeight = ceilingWeight;
    }

    public double baseWeight() {
        return baseWeight;
    }

    public double ceilingWeight() {
        return ceilingWeight;
    }
}
