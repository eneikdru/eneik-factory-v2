package com.eneik.factory.weight;

/**
 * Weight tier of an ontology entity.
 *
 * <p>Each tier rigidly designates three things at once: its base weight, its hard ceiling and
 * its ordinal priority. Because the ceiling lives on the tier itself, no caller can supply a
 * different ceiling for the same tier — the identifier fixes the meaning everywhere.
 */
public enum Tier {

    /** Base classical floor: base 1.0, hard ceiling 1.5. */
    T1(1.0d, 1.5d, 1),

    /** Transitional layer: base 2.5, ceiling 4.0. */
    T2(2.5d, 4.0d, 2),

    /** Modern entities: base 5.0, ceiling 8.0. */
    T3(5.0d, 8.0d, 3);

    private final double baseWeight;
    private final double ceiling;
    private final int priority;

    Tier(double baseWeight, double ceiling, int priority) {
        this.baseWeight = baseWeight;
        this.ceiling = ceiling;
        this.priority = priority;
    }

    /** Base weight of this tier, before any multiplier is applied. */
    public double baseWeight() {
        return baseWeight;
    }

    /** Hard upper bound of the effective weight of any entity in this tier. */
    public double ceiling() {
        return ceiling;
    }

    /** Ordinal priority; a higher value outranks a lower one. */
    public int priority() {
        return priority;
    }
}
